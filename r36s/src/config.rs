//! Réglages enregistrés : serveur, jeton, identifiant d'appareil, préférences de jeu.
use serde::{Deserialize, Serialize};
use std::path::PathBuf;

const DEVICE: bool = cfg!(target_arch = "aarch64");

fn d_res() -> String { "640x360".into() }
fn d_bitrate() -> u32 { 3000 }
fn d_fps() -> u32 { 60 }
fn d_pad() -> String { if DEVICE { "nintendo".into() } else { "xbox".into() } }
fn d_swap() -> bool { DEVICE }

#[derive(Serialize, Deserialize, Clone)]
pub struct Config {
    #[serde(default)]
    pub server: String,
    #[serde(default)]
    pub server_name: String,
    #[serde(default)]
    pub token: Option<String>,
    #[serde(default)]
    pub user: Option<String>,
    #[serde(default)]
    pub device_id: String,
    /// Taille du stream demandée au lancement (Play?res=).
    #[serde(default = "d_res")]
    pub res: String,
    /// Débit vidéo, kbit/s (0 = automatique).
    #[serde(default = "d_bitrate")]
    pub bitrate: u32,
    #[serde(default = "d_fps")]
    pub fps: u32,
    /// Lettres des boutons vues par le jeu : nintendo, xbox, playstation.
    #[serde(default = "d_pad")]
    pub pad: String,
    /// Interface : A à droite (disposition Nintendo de la R36S) au lieu d'en bas.
    #[serde(default = "d_swap")]
    pub swap_ab: bool,
    #[serde(default)]
    pub stats: bool,
    #[serde(default)]
    pub last_tab: String,
}

impl Default for Config {
    fn default() -> Self {
        Config { server: String::new(), server_name: String::new(), token: None, user: None, device_id: String::new(),
            res: d_res(), bitrate: d_bitrate(), fps: d_fps(), pad: d_pad(), swap_ab: d_swap(), stats: false, last_tab: String::new() }
    }
}

/// Dossier des réglages : $JG_CONFIG_DIR, sinon ~/.config/jellygames-r36s.
pub fn dir() -> PathBuf {
    if let Ok(d) = std::env::var("JG_CONFIG_DIR") { return PathBuf::from(d); }
    let base = std::env::var("XDG_CONFIG_HOME").map(PathBuf::from)
        .unwrap_or_else(|_| PathBuf::from(std::env::var("HOME").unwrap_or_else(|_| ".".into())).join(".config"));
    base.join("jellygames-r36s")
}

impl Config {
    pub fn load() -> Config {
        let mut c: Config = std::fs::read_to_string(dir().join("config.json")).ok()
            .and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default();
        if c.device_id.is_empty() {
            let mut b = [0u8; 8];
            if let Ok(mut f) = std::fs::File::open("/dev/urandom") { use std::io::Read; let _ = f.read_exact(&mut b); }
            c.device_id = format!("jg-r36s-{}", b.iter().map(|x| format!("{x:02x}")).collect::<String>());
            c.save();
        }
        // serveur pré-réglé dans le paquet (server.txt, lu par le lanceur)
        if c.server.is_empty() {
            if let Ok(s) = std::env::var("JG_DEFAULT_SERVER") { c.server = s.trim().trim_end_matches('/').to_string(); }
        }
        c
    }

    pub fn logged_in(&self) -> bool { !self.server.is_empty() && self.token.is_some() }

    pub fn save(&self) {
        let d = dir();
        let _ = std::fs::create_dir_all(&d);
        let p = d.join("config.json");
        let tmp = d.join("config.json.tmp");
        if std::fs::write(&tmp, serde_json::to_string_pretty(self).unwrap()).is_ok() {
            #[cfg(unix)] { use std::os::unix::fs::PermissionsExt; let _ = std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o600)); }
            let _ = std::fs::rename(&tmp, &p);
        }
    }
}
