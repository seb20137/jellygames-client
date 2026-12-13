//! Client HTTP Jellyfin + routes du plugin JellyGames (/Games/…).
use serde_json::{json, Value};
use std::time::Duration;

pub const CLIENT: &str = "JellyGames R36S";
pub const VERSION: &str = env!("CARGO_PKG_VERSION");

#[derive(Clone)]
pub struct Api {
    pub base: String,
    pub token: Option<String>,
    device: String,
    device_id: String,
    agent: ureq::Agent,
}

#[derive(Debug, Clone, Default)]
pub struct Game {
    pub id: String,
    pub name: String,
    pub system: String,
    pub description: String,
    pub year: String,
    pub genre: String,
    pub developer: String,
    pub has_cover: bool,
    /// Versions des images : cover, poster, background, logo.
    pub art: std::collections::HashMap<String, u64>,
}

impl Game {
    /// Console affichée, comme dans Jellyfin : platform, sinon system, sinon « PC ».
    pub fn console(&self) -> &str { if self.system.is_empty() { "PC" } else { &self.system } }

    pub fn meta(&self) -> String {
        [self.console(), &self.year, &self.genre].iter().filter(|s| !s.is_empty()).cloned().collect::<Vec<_>>().join(" · ")
    }
}

impl Api {
    pub fn new(base: &str, token: Option<String>, device_id: &str) -> Api {
        let agent: ureq::Agent = ureq::Agent::config_builder()
            .http_status_as_error(false)
            .timeout_global(Some(Duration::from_secs(20)))
            .timeout_connect(Some(Duration::from_secs(5)))
            .build().into();
        let device = std::env::var("JG_DEVICE").unwrap_or_else(|_| if cfg!(target_arch = "aarch64") { "R36S".into() } else { "PC".into() });
        Api { base: base.trim_end_matches('/').to_string(), token, device, device_id: device_id.to_string(), agent }
    }

    fn auth(&self) -> String {
        let mut h = format!("MediaBrowser Client=\"{CLIENT}\", Device=\"{}\", DeviceId=\"{}\", Version=\"{VERSION}\"", self.device, self.device_id);
        if let Some(t) = &self.token { h += &format!(", Token=\"{t}\""); }
        h
    }

    pub fn url(&self, path: &str) -> String { format!("{}{}", self.base, path) }

    /// Requête vers Jellyfin ; renvoie le corps, ou une erreur lisible.
    pub fn request(&self, method: &str, path: &str, body: Option<Value>) -> Result<String, String> {
        let url = self.url(path);
        let auth = self.auth();
        let res = match (method, body) {
            ("GET", _) => self.agent.get(&url).header("Authorization", &auth).header("Accept", "application/json").call(),
            ("DELETE", _) => self.agent.delete(&url).header("Authorization", &auth).call(),
            (_, Some(b)) => self.agent.post(&url).header("Authorization", &auth).header("Accept", "application/json").send_json(b),
            (_, None) => self.agent.post(&url).header("Authorization", &auth).header("Accept", "application/json").send_empty(),
        };
        let mut r = res.map_err(|e| format!("{method} {path} : {e}"))?;
        let code = r.status().as_u16();
        let text = r.body_mut().read_to_string().unwrap_or_default();
        if code >= 400 {
            let msg = error_text(&text);
            return Err(match code {
                401 => "Connexion refusée : identifiants invalides ou session expirée.".into(),
                404 if path.starts_with("/Games") && (msg.is_empty() || msg.starts_with('<')) =>
                    "Le plugin JellyGames n'est pas installé sur ce serveur.".into(),
                _ if msg.is_empty() => format!("Erreur du serveur (HTTP {code})"),
                _ => msg,
            });
        }
        Ok(text)
    }

    pub fn json(&self, method: &str, path: &str, body: Option<Value>) -> Result<Value, String> {
        let t = self.request(method, path, body)?;
        if t.trim().is_empty() { return Ok(Value::Null); }
        serde_json::from_str(&t).map_err(|e| format!("Réponse illisible ({e})"))
    }

    /// Vérifie un serveur ; renvoie (nom, adresse finale) en suivant les redirections
    /// (http → https : les POST ne survivent pas à une redirection, il faut garder l'adresse finale).
    pub fn probe(&self) -> Result<(String, String), String> {
        use ureq::ResponseExt;
        let path = "/System/Info/Public";
        let mut r = self.agent.get(&self.url(path)).header("Accept", "application/json").call().map_err(|e| e.to_string())?;
        if r.status().as_u16() != 200 { return Err(format!("HTTP {}", r.status().as_u16())); }
        let fin = r.get_uri().to_string();
        let base = fin.split_once(path).map(|(b, _)| b.to_string()).unwrap_or_else(|| self.base.clone());
        let v: Value = serde_json::from_str(&r.body_mut().read_to_string().unwrap_or_default()).map_err(|_| "Ce n'est pas un serveur Jellyfin".to_string())?;
        let name = v["ServerName"].as_str().ok_or("Ce n'est pas un serveur Jellyfin")?.trim().to_string();
        Ok((name, base.trim_end_matches('/').to_string()))
    }

    pub fn server_name(&self) -> Result<String, String> {
        let v = self.json("GET", "/System/Info/Public", None)?;
        Ok(v["ServerName"].as_str().unwrap_or("Jellyfin").to_string())
    }

    /// Connexion par nom et mot de passe : renvoie (jeton, nom).
    pub fn login(&self, user: &str, pw: &str) -> Result<(String, String), String> {
        let v = self.json("POST", "/Users/AuthenticateByName", Some(json!({"Username": user, "Pw": pw})))?;
        let tok = v["AccessToken"].as_str().ok_or("Pas de jeton dans la réponse")?.to_string();
        Ok((tok, v["User"]["Name"].as_str().unwrap_or(user).to_string()))
    }

    /// Connexion rapide : (code à afficher, secret).
    pub fn quick_connect_start(&self) -> Result<(String, String), String> {
        let v = self.json("POST", "/QuickConnect/Initiate", None)?;
        Ok((v["Code"].as_str().unwrap_or("").into(), v["Secret"].as_str().unwrap_or("").into()))
    }

    pub fn quick_connect_ready(&self, secret: &str) -> Result<bool, String> {
        let v = self.json("GET", &format!("/QuickConnect/Connect?secret={secret}"), None)?;
        Ok(v["Authenticated"].as_bool().unwrap_or(false))
    }

    pub fn quick_connect_finish(&self, secret: &str) -> Result<(String, String), String> {
        let v = self.json("POST", "/Users/AuthenticateWithQuickConnect", Some(json!({"Secret": secret})))?;
        let tok = v["AccessToken"].as_str().ok_or("Pas de jeton dans la réponse")?.to_string();
        Ok((tok, v["User"]["Name"].as_str().unwrap_or("").to_string()))
    }

    /// Jeux prêts et partie en cours du joueur, avec la réponse brute (gardée sur disque pour
    /// afficher l'accueil tout de suite au lancement suivant).
    pub fn library(&self) -> Result<(Vec<Game>, Option<Value>, String), String> {
        let t = self.request("GET", "/Games/Library", None)?;
        let (g, s) = parse_library(&t)?;
        Ok((g, s, t))
    }
}

pub fn parse_library(t: &str) -> Result<(Vec<Game>, Option<Value>), String> {
        let v: Value = serde_json::from_str(t).map_err(|e| format!("Réponse illisible ({e})"))?;
        let s = |g: &Value, k: &str| g[k].as_str().unwrap_or("").trim().to_string();
        let games = v["games"].as_array().map(|a| a.iter()
            .filter(|g| g["ready"].as_bool() != Some(false) && g["unavailable"].is_null() && g["install"].is_null())
            .map(|g| Game {
                id: s(g, "id"),
                name: s(g, "name"),
                // la catégorie de Jellyfin : platform (ex. « Nintendo 64 » pour une recomp), sinon system
                system: Some(s(g, "platform")).filter(|x| !x.is_empty()).unwrap_or_else(|| s(g, "system")),
                description: s(g, "description"),
                year: s(g, "year"),
                genre: s(g, "genre"),
                developer: s(g, "developer"),
                has_cover: g["hasCover"].as_bool().unwrap_or(false),
                art: g["art"].as_object().map(|o| o.iter().filter_map(|(k, v)| v.as_u64().map(|n| (k.clone(), n))).collect()).unwrap_or_default(),
            }).collect()).unwrap_or_default();
        let mut games: Vec<Game> = games;
        games.sort_by_cached_key(|g| g.name.to_lowercase());
        let session = if v["session"].is_object() { Some(v["session"].clone()) } else { None };
        Ok((games, session))
}

impl Api {

    /// Corps brut (images).
    pub fn bytes(&self, path: &str) -> Result<Vec<u8>, String> {
        let mut r = self.agent.get(&self.url(path)).header("Authorization", &self.auth()).call().map_err(|e| e.to_string())?;
        if r.status().as_u16() != 200 { return Err(format!("HTTP {}", r.status().as_u16())); }
        r.body_mut().with_config().limit(32 * 1024 * 1024).read_to_vec().map_err(|e| e.to_string())
    }

    pub fn logout(&self) { let _ = self.request("POST", "/Sessions/Logout", None); }

    /// `res` : taille d'écran pour cette partie seulement (640x360, 854x480… ; plugin ≥ 1.0.1).
    pub fn play(&self, id: &str, pad: &str, res: &str) -> Result<Value, String> {
        self.json("POST", &format!("/Games/{id}/Play?pad={pad}&res={res}"), None)
    }

    pub fn session(&self) -> Result<Option<Value>, String> {
        let v = self.json("GET", "/Games/Session", None)?;
        Ok(if v.is_null() { None } else { Some(v) })
    }

    pub fn stop(&self) { let _ = self.request("DELETE", "/Games/Session", None); }

    /// Adresse complète du stream (l'agent peut renvoyer une adresse relative).
    pub fn stream_url(&self, raw: &str) -> String {
        if raw.starts_with("http") { raw.to_string() } else { format!("{}/{}", self.base, raw.trim_start_matches('/')) }
    }

    /// Serveurs ICE (STUN/TURN) du stream, au format libdatachannel.
    pub fn ice_servers(&self, prefix: &str) -> Result<Vec<String>, String> {
        let mut r = self.agent.get(&format!("{prefix}/turn")).call().map_err(|e| e.to_string())?;
        if r.status().as_u16() != 200 { return Err(format!("HTTP {}", r.status().as_u16())); }
        let v: Value = serde_json::from_str(&r.body_mut().read_to_string().unwrap_or_default()).map_err(|e| e.to_string())?;
        let mut out = Vec::new();
        for s in v["iceServers"].as_array().into_iter().flatten() {
            let urls: Vec<String> = match &s["urls"] {
                Value::Array(a) => a.iter().filter_map(|u| u.as_str().map(String::from)).collect(),
                Value::String(u) => vec![u.clone()],
                _ => vec![],
            };
            for u in urls {
                match (s["username"].as_str(), s["credential"].as_str(), u.split_once(':')) {
                    (Some(user), Some(cred), Some((scheme, rest))) if scheme.starts_with("turn") =>
                        out.push(format!("{scheme}:{}:{}@{rest}", enc(user), enc(cred))),
                    _ => out.push(u),
                }
            }
        }
        Ok(out)
    }
}

fn enc(s: &str) -> String {
    s.bytes().map(|b| if b.is_ascii_alphanumeric() || b"-._~".contains(&b) { (b as char).to_string() } else { format!("%{b:02X}") }).collect()
}

/// Les erreurs arrivent en chaîne JSON ou en {message|detail|title}.
fn error_text(t: &str) -> String {
    let t = t.trim();
    match serde_json::from_str::<Value>(t) {
        Ok(Value::String(s)) => s,
        Ok(v) => ["message", "detail", "title", "Message"].iter().find_map(|k| v[k].as_str().map(String::from)).unwrap_or_default(),
        Err(_) => t.chars().take(200).collect(),
    }
}
