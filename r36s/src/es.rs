//! Catégorie « JellyGames » d'EmulationStation (ArkOS, dArkOS…) : un script par jeu qui lance
//! directement la partie, et un gamelist.xml avec le nom, la description et l'affiche de chaque jeu.
//!
//! Le lanceur (launch.sh) donne JG_ES_DIR (dossier de la catégorie, ex. /roms/jellygames) et
//! JG_LAUNCHER (son propre chemin). Quand la catégorie change, conf/es_reload est créé : le lanceur
//! redémarre alors EmulationStation en quittant pour qu'elle apparaisse.
use crate::api::{Api, Game};
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};

/// Repère des fichiers écrits par JellyGames (seuls ceux-là sont effacés).
const MARK: &str = "# jellygames";
static RUNNING: AtomicBool = AtomicBool::new(false);

fn env_path(k: &str) -> Option<PathBuf> { std::env::var(k).ok().filter(|s| !s.is_empty()).map(PathBuf::from) }

/// Met la catégorie à jour en arrière-plan (sans effet hors de la console).
pub fn sync(games: &[Game], api: &Api) {
    let (Some(dir), Some(launcher)) = (env_path("JG_ES_DIR"), env_path("JG_LAUNCHER")) else { return };
    if RUNNING.swap(true, Ordering::SeqCst) { return; }
    let (games, api) = (games.to_vec(), api.clone());
    let _ = std::thread::Builder::new().name("emulationstation".into()).spawn(move || {
        if let Err(e) = run(&dir, &launcher, &games, &api) { crate::log!("catégorie EmulationStation : {e}"); }
        unsafe extern "C" { fn malloc_trim(pad: usize) -> i32; }
        unsafe { malloc_trim(0); }
        RUNNING.store(false, Ordering::SeqCst);
    });
}

fn safe(id: &str) -> String { id.chars().map(|c| if c.is_ascii_alphanumeric() || "._-".contains(c) { c } else { '_' }).collect() }

fn xml(s: &str) -> String {
    s.chars().filter(|c| !c.is_control() || *c == '\n').map(|c| match c {
        '&' => "&amp;".into(), '<' => "&lt;".into(), '>' => "&gt;".into(), '"' => "&quot;".into(), '\'' => "&apos;".into(), c => c.to_string(),
    }).collect()
}

fn script(launcher: &Path, id: Option<&str>) -> String {
    let l = launcher.display().to_string().replace('"', "\\\"");
    match id {
        Some(id) => format!("#!/bin/bash\n{MARK}\nexec \"{l}\" --play \"{id}\"\n"),
        None => format!("#!/bin/bash\n{MARK}\nexec \"{l}\"\n"),
    }
}

/// Écrit seulement si le contenu change ; renvoie true si le fichier a changé.
fn put(path: &Path, data: &[u8], exec: bool) -> std::io::Result<bool> {
    if std::fs::read(path).ok().as_deref() == Some(data) { return Ok(false); }
    let tmp = path.with_extension("tmp");
    std::fs::write(&tmp, data)?;
    #[cfg(unix)] if exec { use std::os::unix::fs::PermissionsExt; let _ = std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o755)); }
    std::fs::rename(&tmp, path)?;
    Ok(true)
}

/// Affiche du jeu : (nom du fichier, adresse).
fn poster(g: &Game) -> Option<(String, String)> {
    for n in ["poster", "cover"] {
        if let Some(v) = g.art.get(n) { return Some((format!("{}-{n}-{v}.jpg", safe(&g.id)), format!("/Games/Art/{}/{n}?v={v}", g.id))); }
    }
    g.has_cover.then(|| (format!("{}-cover.jpg", safe(&g.id)), format!("/Games/Cover/{}", g.id)))
}

fn gamelist(dir: &Path, games: &[Game]) -> String {
    let mut x = String::from("<?xml version=\"1.0\"?>\n<gameList>\n");
    x += "\t<game>\n\t\t<path>./JellyGames.sh</path>\n\t\t<name>JellyGames</name>\n";
    x += "\t\t<desc>Ouvre JellyGames : tous tes jeux, la partie en cours, les réglages.</desc>\n";
    if dir.join("images/jellygames.png").exists() { x += "\t\t<image>./images/jellygames.png</image>\n"; }
    x += "\t</game>\n";
    for g in games {
        x += &format!("\t<game>\n\t\t<path>./{}.sh</path>\n\t\t<name>{}</name>\n", safe(&g.id), xml(&g.name));
        if !g.description.is_empty() { x += &format!("\t\t<desc>{}</desc>\n", xml(&g.description)); }
        if let Some((f, _)) = poster(g) {
            if dir.join("images").join(&f).exists() { x += &format!("\t\t<image>./images/{f}</image>\n"); }
        }
        if g.year.len() == 4 && g.year.chars().all(|c| c.is_ascii_digit()) { x += &format!("\t\t<releasedate>{}0101T000000</releasedate>\n", g.year); }
        if !g.developer.is_empty() { x += &format!("\t\t<developer>{}</developer>\n", xml(&g.developer)); }
        let genre = [g.console(), &g.genre].iter().filter(|s| !s.is_empty()).cloned().collect::<Vec<_>>().join(" · ");
        x += &format!("\t\t<genre>{}</genre>\n\t</game>\n", xml(&genre));
    }
    x + "</gameList>\n"
}

fn run(dir: &Path, launcher: &Path, games: &[Game], api: &Api) -> std::io::Result<()> {
    let t0 = std::time::Instant::now();
    let img = dir.join("images");
    std::fs::create_dir_all(&img)?;
    let mut changed = false;
    // scripts : JellyGames.sh (l'accueil) + un par jeu ; les anciens (jeux retirés) partent
    let mut keep: HashSet<String> = HashSet::from(["JellyGames.sh".to_string()]);
    changed |= put(&dir.join("JellyGames.sh"), script(launcher, None).as_bytes(), true)?;
    for g in games {
        let f = format!("{}.sh", safe(&g.id));
        changed |= put(&dir.join(&f), script(launcher, Some(&g.id)).as_bytes(), true)?;
        keep.insert(f);
    }
    for e in std::fs::read_dir(dir)?.flatten() {
        let name = e.file_name().to_string_lossy().to_string();
        if name.ends_with(".sh") && !keep.contains(&name)
            && std::fs::read_to_string(e.path()).map(|t| t.contains(MARK)).unwrap_or(false) {
            let _ = std::fs::remove_file(e.path());
            changed = true;
        }
    }
    // liste avec les affiches déjà là, puis les affiches manquantes, puis la liste à jour
    let list = dir.join("gamelist.xml");
    changed |= put(&list, gamelist(dir, games).as_bytes(), false)?;
    let mut keep_img: HashSet<String> = HashSet::from(["jellygames.png".to_string()]);
    let mut fetched = 0;
    for g in games {
        let Some((f, url)) = poster(g) else { continue };
        keep_img.insert(f.clone());
        let path = img.join(&f);
        if path.exists() { continue; }
        let Ok(bytes) = api.bytes(&url) else { continue };
        let Ok(im) = image::load_from_memory(&bytes) else { continue };
        drop(bytes);
        // 300 px de haut : net sur l'écran 640×480, ~25 Ko
        let t = im.thumbnail(400, 300).to_rgb8();
        drop(im);
        let mut out = std::io::Cursor::new(Vec::new());
        if image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, 85).encode_image(&t).is_ok() {
            put(&path, out.get_ref(), false)?;
            fetched += 1;
        }
    }
    for e in std::fs::read_dir(&img)?.flatten() {
        let name = e.file_name().to_string_lossy().to_string();
        if !keep_img.contains(&name) { let _ = std::fs::remove_file(e.path()); }
    }
    changed |= put(&list, gamelist(dir, games).as_bytes(), false)?;
    if changed {
        let _ = std::fs::write(crate::config::dir().join("es_reload"), b"");
        crate::log!("catégorie EmulationStation à jour : {} jeux, {fetched} affiches ({:.1} s)", games.len(), t0.elapsed().as_secs_f32());
    }
    Ok(())
}

/// Ajoute la catégorie JellyGames à es_systems.cfg, sur le modèle de celle des Ports (même
/// commande de lancement, propre au firmware). None si elle y est déjà.
pub fn install_system(cfg: &str, es_dir: &str) -> Option<String> {
    if cfg.contains("<name>jellygames</name>") { return None; }
    let tag = |block: &str, t: &str, v: &str| -> String {
        let (open, close) = (format!("<{t}>"), format!("</{t}>"));
        match (block.find(&open), block.find(&close)) {
            (Some(a), Some(b)) if b > a => format!("{}{open}{v}{}", &block[..a], &block[b..]),
            _ => block.replacen("</system>", &format!("\t{open}{v}{close}\n\t</system>"), 1),
        }
    };
    let ports = cfg.find("<name>ports</name>").and_then(|i| {
        let a = cfg[..i].rfind("<system>")?;
        let b = i + cfg[i..].find("</system>")? + "</system>".len();
        Some(cfg[a..b].to_string())
    });
    let mut block = ports.unwrap_or_else(|| "<system>\n\t\t<name></name>\n\t\t<command>%ROM%</command>\n\t</system>".into());
    block = tag(&block, "name", "jellygames");
    block = tag(&block, "fullname", "JellyGames");
    block = tag(&block, "path", &format!("{}/", es_dir.trim_end_matches('/')));
    block = tag(&block, "extension", ".sh .SH");
    block = tag(&block, "platform", "jellygames");
    block = tag(&block, "theme", "jellygames");
    let end = cfg.rfind("</systemList>")?;
    Some(format!("{}\t{block}\n{}", &cfg[..end], &cfg[end..]))
}

#[cfg(test)]
mod tests {
    #[test]
    fn install() {
        let cfg = "<systemList>\n\t<system>\n\t\t<name>nes</name>\n\t\t<path>/roms/nes/</path>\n\t</system>\n\t<system>\n\t\t<name>ports</name>\n\t\t<fullname>Ports</fullname>\n\t\t<path>/roms/ports/</path>\n\t\t<extension>.sh .SH</extension>\n\t\t<command>sudo chmod 666 /dev/tty1; %ROM% 2>&amp;1 | tee -a /dev/tty1</command>\n\t\t<platform>pc</platform>\n\t\t<theme>ports</theme>\n\t</system>\n</systemList>\n";
        let out = super::install_system(cfg, "/roms/jellygames").unwrap();
        assert!(out.contains("<name>ports</name>"));
        assert!(out.contains("<name>jellygames</name>\n\t\t<fullname>JellyGames</fullname>\n\t\t<path>/roms/jellygames/</path>"));
        assert_eq!(out.matches("%ROM% 2>&amp;1 | tee -a /dev/tty1").count(), 2);
        assert!(out.trim_end().ends_with("</systemList>"));
        assert!(super::install_system(&out, "/roms/jellygames").is_none());
    }
}
