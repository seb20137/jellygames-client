//! JellyGames pour R36S (ArkOS / dArkOS) et PC Linux.
//!
//!   jellygames                         l'application (plein écran sur la console)
//!   jellygames --window 960x720        fenêtre plus grande sur PC (défaut 640x480)
//!   jellygames --fullscreen | --play <id-du-jeu>
//!   jellygames login <serveur> <utilisateur>   (mot de passe : JG_PASSWORD ou demandé)
//!   jellygames quickconnect <serveur>
//!   jellygames games                   (liste des jeux)
//!
//! En jeu : Select + Start tenus 1 s (ou Échap) = menu.
mod api;
mod app;
mod art;
mod audio;
mod config;
mod es;
mod input;
mod log;
mod osk;
mod pad;
mod player;
mod rtc;
mod signal;
mod stream;
mod ui;
mod video;

use api::Api;
use config::Config;
use sdl2::event::Event;
use std::collections::HashMap;
use std::time::{Duration, Instant};

fn main() {
    log::init();
    let args: Vec<String> = std::env::args().skip(1).collect();
    let r = match args.first().map(String::as_str) {
        Some("login") => cmd_login(&args[1..]),
        Some("quickconnect") => cmd_quickconnect(&args[1..]),
        Some("games") => cmd_games(),
        // lanceur de la console : ajoute la catégorie à es_systems.cfg (copie modifiée dans <sortie>)
        Some("--es-install") => match (args.get(1), args.get(2), args.get(3)) {
            (Some(src), Some(out), Some(dir)) => std::fs::read_to_string(src).map_err(|e| e.to_string()).and_then(|t| match es::install_system(&t, dir) {
                Some(n) => std::fs::write(out, n).map_err(|e| e.to_string()),
                None => Err("catégorie déjà présente".into()),
            }),
            _ => Err("usage : --es-install <es_systems.cfg> <sortie> <dossier>".into()),
        },
        Some("-h") | Some("--help") | Some("help") => { eprintln!("{}", usage()); Ok(()) }
        _ => run(&args),
    };
    if let Err(e) = r { log!("erreur : {e}"); std::process::exit(1); }
}

fn usage() -> String {
    include_str!("main.rs").lines().skip(2).take(7).map(|l| l.trim_start_matches("//!")).collect::<Vec<_>>().join("\n")
}

fn normalize(server: &str) -> String {
    let s = server.trim().trim_end_matches('/');
    if s.starts_with("http") { s.into() } else { format!("http://{s}") }
}

fn cmd_login(a: &[String]) -> Result<(), String> {
    let (Some(server), Some(user)) = (a.first(), a.get(1)) else { return Err("usage : login <serveur> <utilisateur>".into()) };
    let pw = match std::env::var("JG_PASSWORD") {
        Ok(p) => p,
        Err(_) => { eprint!("Mot de passe : "); let mut s = String::new(); std::io::stdin().read_line(&mut s).map_err(|e| e.to_string())?; s.trim_end_matches(['\r', '\n']).to_string() }
    };
    let mut c = Config::load();
    let server = normalize(server);
    let api = Api::new(&server, None, &c.device_id);
    c.server_name = api.server_name()?;
    let (tok, name) = api.login(user, &pw)?;
    c.server = server; c.token = Some(tok); c.user = Some(name.clone()); c.save();
    log!("connecté à {} en tant que {name} (réglages : {})", c.server_name, config::dir().display());
    Ok(())
}

fn cmd_quickconnect(a: &[String]) -> Result<(), String> {
    let Some(server) = a.first() else { return Err("usage : quickconnect <serveur>".into()) };
    let mut c = Config::load();
    let server = normalize(server);
    let api = Api::new(&server, None, &c.device_id);
    c.server_name = api.server_name()?;
    let (code, secret) = api.quick_connect_start()?;
    println!("\n  Code de connexion rapide : {code}\n  (Jellyfin → ton profil → Connexion rapide)\n");
    let t0 = Instant::now();
    while !api.quick_connect_ready(&secret)? {
        if t0.elapsed() > Duration::from_secs(300) { return Err("Code expiré".into()); }
        std::thread::sleep(Duration::from_secs(2));
    }
    let (tok, name) = api.quick_connect_finish(&secret)?;
    c.server = server; c.token = Some(tok); c.user = Some(name.clone()); c.save();
    log!("connecté en tant que {name}");
    Ok(())
}

fn cmd_games() -> Result<(), String> {
    let c = Config::load();
    if !c.logged_in() { return Err("Pas connecté : lance d'abord « login » ou « quickconnect », ou l'application.".into()); }
    for g in Api::new(&c.server, c.token.clone(), &c.device_id).library()?.0 { println!("{:<50} {:<16} {}", g.id, g.console(), g.name); }
    Ok(())
}

fn run(a: &[String]) -> Result<(), String> {
    let device = cfg!(target_arch = "aarch64");
    let (mut win, mut full, mut play) = ((640u32, 480u32), device, None);
    let mut i = 0;
    while i < a.len() {
        match a[i].as_str() {
            "--window" => {
                let v = a.get(i + 1).ok_or("--window LxH")?;
                let (w, h) = v.split_once('x').ok_or("--window LxH")?;
                win = (w.parse().map_err(|_| "--window")?, h.parse().map_err(|_| "--window")?);
                full = false;
                i += 1;
            }
            "--fullscreen" => full = true,
            "--windowed" => full = false,
            "--play" => { play = a.get(i + 1).cloned(); i += 1; }
            s => return Err(format!("option inconnue : {s}\n{}", usage())),
        }
        i += 1;
    }
    let cfg = Config::load();
    rtc::init_logger();

    sdl2::hint::set("SDL_RENDER_SCALE_QUALITY", "1");
    let sdl = sdl2::init()?;
    let vid = sdl.video()?;
    let ctl = sdl.game_controller()?;
    let audio = sdl.audio()?;
    for var in ["JG_PAD_DB", "SDL_GAMECONTROLLERCONFIG_FILE"] {
        if let Ok(p) = std::env::var(var) {
            match ctl.load_mappings(&p) { Ok(n) => log!("{n} correspondances de manettes lues dans {p}"), Err(e) => log!("{p} : {e}") }
        }
    }
    let mut wb = vid.window("JellyGames", win.0, win.1);
    if full { wb.fullscreen_desktop(); } else { wb.position_centered(); }
    let window = wb.build().map_err(|e| e.to_string())?;
    let mut canvas = window.into_canvas().accelerated().present_vsync().build().map_err(|e| e.to_string())?;
    canvas.set_logical_size(ui::W as u32, ui::H as u32).map_err(|e| e.to_string())?;
    sdl.mouse().show_cursor(!full);
    let (ow, oh) = canvas.output_size()?;
    log!("JellyGames R36S {} — affichage {} {ow}x{oh}, rendu {}", api::VERSION, vid.current_video_driver(), canvas.info().name);
    let mut g = ui::Gfx::new(canvas);

    let mut app = app::App::new(cfg, audio, play);
    let mut input = input::Input::new(app.cfg.swap_ab);
    let mut controllers = HashMap::new();
    let mut names: HashMap<u32, String> = HashMap::new();
    let mut joysticks = HashMap::new();
    let joy = sdl.joystick()?;
    let mut events = sdl.event_pump()?;
    let mut navs = Vec::new();
    let mut script = Script::load();

    while !app.quit {
        if let Some(sc) = script.as_mut() { sc.step(&mut navs, &mut app, &mut g); }
        for ev in events.poll_iter() {
            match &ev {
                Event::Quit { .. } => app.quit = true,
                Event::ControllerDeviceAdded { which, .. } => {
                    if let Ok(c) = ctl.open(*which) {
                        log!("manette : {} — {}", c.name(), c.mapping());
                        names.insert(c.instance_id(), c.name());
                        controllers.insert(c.instance_id(), c);
                    }
                }
                Event::ControllerDeviceRemoved { which, .. } => { controllers.remove(which); }
                Event::JoyDeviceAdded { which, .. } if !ctl.is_game_controller(*which) => {
                    // sans correspondance SDL, la manette ne servira pas : on le dit dans le journal
                    if let Ok(j) = joy.open(*which) {
                        log!("manette sans correspondance SDL : « {} » guid {} ({} boutons, {} axes) — ajoute-la à gamecontrollerdb.txt",
                            j.name(), j.guid(), j.num_buttons(), j.num_axes());
                        joysticks.insert(j.instance_id(), j);
                    }
                }
                _ => {}
            }
            if !app.raw_event(&ev, &names) { input.event(&ev, &mut navs); }
        }
        input.swap_ab = app.cfg.swap_ab;
        input.text_mode = app.text_mode();
        if app.in_game() { input.clear(); navs.clear(); } else { input.repeat(&mut navs); }
        for t in input.typed.drain(..) { app.typed(&t); }
        for n in navs.drain(..) { app.nav(n); }
        app.update(&mut g);
        g.canvas.set_draw_color(ui::BG);
        g.canvas.clear();
        app.draw(&mut g);
        if let Some(sc) = script.as_mut() { sc.shoot(&mut g); }
        g.canvas.present();
    }
    app.cfg.save();
    drop(joysticks);
    Ok(())
}

/// Tests automatiques (JG_SCRIPT=fichier) : une commande par ligne —
/// `wait 1.5`, une navigation (`Right`, `Accept`, `Back`, `Start`…), `type texte`, `shot nom.png`, `quit`.
struct Script { lines: Vec<String>, until: Instant, shot: Option<String> }

impl Script {
    fn load() -> Option<Script> {
        let p = std::env::var("JG_SCRIPT").ok()?;
        let t = std::fs::read_to_string(&p).ok()?;
        Some(Script { lines: t.lines().rev().map(String::from).collect(), until: Instant::now() + Duration::from_millis(500), shot: None })
    }

    fn step(&mut self, navs: &mut Vec<input::Nav>, app: &mut app::App, _g: &mut ui::Gfx) {
        use input::Nav::*;
        while Instant::now() >= self.until && self.shot.is_none() {
            let Some(l) = self.lines.pop() else { return };
            let (cmd, arg) = l.trim().split_once(' ').unwrap_or((l.trim(), ""));
            match cmd {
                "" => {}
                "wait" => self.until = Instant::now() + Duration::from_secs_f32(arg.parse().unwrap_or(1.0)),
                "shot" => self.shot = Some(arg.to_string()),
                "type" => app.typed(arg),
                "quit" => app.quit = true,
                "menu" => app.open_game_menu(),
                n => {
                    let nav = match n { "Up" => Up, "Down" => Down, "Left" => Left, "Right" => Right, "Accept" => Accept, "Back" => Back,
                        "X" => X, "Y" => Y, "L" => L, "R" => R, "Start" => Start, "Select" => Select, "Home" => Home, _ => { log!("script : {n} ?"); continue } };
                    navs.push(nav);
                    self.until = Instant::now() + Duration::from_millis(250);
                }
            }
        }
    }

    fn shoot(&mut self, g: &mut ui::Gfx) {
        let Some(name) = self.shot.take() else { return };
        let (w, h) = g.canvas.output_size().unwrap_or((640, 480));
        match g.canvas.read_pixels(None, sdl2::pixels::PixelFormatEnum::ABGR8888) {
            Ok(px) => match image::RgbaImage::from_raw(w, h, px) {
                Some(img) => { let _ = img.save(&name); log!("capture : {name}"); }
                None => log!("capture impossible"),
            },
            Err(e) => log!("capture : {e}"),
        }
    }
}
