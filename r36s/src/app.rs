//! L'application : écrans (serveur, connexion, accueil, fiche, lancement, jeu, réglages),
//! navigation à la manette, appels réseau sur des fils de fond.
use crate::api::{self, Api, Game};
use crate::art::{Art, Kind};
use crate::config::Config;
use crate::input::Nav;
use crate::osk::{Osk, OskResult};
use crate::player::{self, Player};
use crate::stream::Settings;
use crate::ui::{self, Align, Font, Gfx, rgba};
use crate::log;
use serde_json::Value;
use sdl2::event::Event;
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{Receiver, Sender, channel};
use std::sync::Arc;
use std::time::{Duration, Instant};

type Job = Box<dyn FnOnce(&mut App) + Send>;

enum LoginMode {
    Choice(usize),
    Quick { code: String, secret: String, polling: bool },
    Password { user: String, pass: String, focus: usize },
}

struct Launch { game: Game, msg: String, progress: f32, start: Instant, cancel: Arc<AtomicBool> }

enum Screen {
    Setup { focus: usize },
    Login(LoginMode),
    Home,
    Detail { id: String, focus: usize },
    Launch(Launch),
    Play(Box<Player>),
    Settings { focus: usize },
}

#[derive(Clone, Copy, PartialEq)]
enum OskTarget { Server, User, Pass }

#[derive(Clone)]
enum DialogKind { QuitApp, PlayOver(Game), Logout, StopSession }

struct Dialog { title: String, text: String, options: Vec<&'static str>, focus: usize, kind: DialogKind }

pub struct App {
    pub cfg: Config,
    api: Option<Api>,
    art: Option<Art>,
    screen: Screen,
    osk: Option<(Osk, OskTarget)>,
    dialog: Option<Dialog>,
    toast: Option<(String, Instant)>,
    busy: bool,
    tx: Sender<Job>,
    rx: Receiver<Job>,
    server_edit: String,
    games: Vec<Game>,
    tabs: Vec<String>,
    tab: usize,
    sel: HashMap<String, usize>,
    anim: f32,
    session: Option<Value>,
    loaded: bool,
    loading: bool,
    pub quit: bool,
    audio: sdl2::AudioSubsystem,
    last_session_poll: Instant,
    t0: Instant,
    autoplay: Option<String>,
    /// Lancé depuis EmulationStation pour un jeu : on revient à la console en quittant le jeu.
    direct: bool,
}

fn library_cache() -> std::path::PathBuf { crate::config::dir().join("library.json") }

const QUALITIES: [(&str, &str); 3] = [("640x360", "640×360 (écran R36S)"), ("854x480", "854×480"), ("1280x720", "1280×720 (720p)")];
const BITRATES: [u32; 5] = [2000, 3000, 5000, 8000, 0];
const PADS: [(&str, &str); 3] = [("nintendo", "Nintendo"), ("xbox", "Xbox"), ("playstation", "PlayStation")];

fn cycle<T: PartialEq + Copy>(list: &[T], cur: T, dir: i32) -> T {
    let i = list.iter().position(|x| *x == cur).unwrap_or(0) as i32;
    list[((i + dir).rem_euclid(list.len() as i32)) as usize]
}

/// Adresses à essayer : celle tapée, ou https puis http si aucun protocole (ou « http:// » seul
/// pré-rempli suivi d'un nom de domaine) n'est vraiment choisi.
fn candidates(server: &str) -> Vec<String> {
    let s = server.trim().trim_end_matches('/');
    let bare = s.strip_prefix("https://").or_else(|| s.strip_prefix("http://")).unwrap_or(s);
    if s.starts_with("https://") { vec![s.into()] }
    else { vec![format!("https://{bare}"), format!("http://{bare}")] }
}

impl App {
    pub fn new(cfg: Config, audio: sdl2::AudioSubsystem, autoplay: Option<String>) -> App {
        let (tx, rx) = channel();
        let server_edit = if cfg.server.is_empty() { "http://".into() } else { cfg.server.clone() };
        let mut app = App {
            cfg, api: None, art: None, screen: Screen::Setup { focus: 0 }, osk: None, dialog: None, toast: None, busy: false,
            tx, rx, server_edit, games: Vec::new(), tabs: vec!["Tous".into()], tab: 0, sel: HashMap::new(), anim: 0.0,
            session: None, loaded: false, loading: false, quit: false, audio, last_session_poll: Instant::now(), t0: Instant::now(), direct: autoplay.is_some(), autoplay,
        };
        if app.cfg.logged_in() { app.logged_in(); }
        else if !app.cfg.server.is_empty() { app.check_server(); } // serveur pré-réglé : droit à la connexion
        app
    }

    // ------------------------------------------------------------------ tâches de fond

    fn job<R: Send + 'static>(&self, work: impl FnOnce() -> R + Send + 'static, done: impl FnOnce(&mut App, R) + Send + 'static) {
        let tx = self.tx.clone();
        std::thread::spawn(move || {
            let r = work();
            let _ = tx.send(Box::new(move |app: &mut App| done(app, r)));
        });
    }

    fn toast(&mut self, s: impl Into<String>) {
        let s = s.into();
        log!("message : {s}");
        self.toast = Some((s, Instant::now()));
    }

    fn api(&self) -> Api { self.api.clone().expect("api") }

    // ------------------------------------------------------------------ connexion

    fn logged_in(&mut self) {
        let api = Api::new(&self.cfg.server, self.cfg.token.clone(), &self.cfg.device_id);
        self.art = Some(Art::new(api.clone()));
        self.api = Some(api);
        // la bibliothèque du dernier lancement s'affiche tout de suite ; le serveur la rafraîchit
        if let Ok(t) = std::fs::read_to_string(library_cache()) {
            if let Ok((games, _)) = crate::api::parse_library(&t) { self.set_games(games); }
        }
        let cached = self.autoplay.as_ref().and_then(|id| self.game(id));
        if let Some(g) = cached {
            self.autoplay = None;
            self.launch(g);
            self.refresh();
        } else {
            self.enter_home();
        }
    }

    fn check_server(&mut self) {
        let tries = candidates(&self.server_edit);
        self.busy = true;
        let dev = self.cfg.device_id.clone();
        self.job(move || {
            let mut err = String::new();
            for t in &tries {
                match Api::new(t, None, &dev).probe() {
                    Ok(r) => return Ok(r),
                    Err(e) => { log!("{t} : {e}"); if err.is_empty() || t.starts_with("http://") && !tries[0].starts_with("https://") { err = e; } }
                }
            }
            Err(err)
        }, move |app, r| {
            app.busy = false;
            match r {
                Ok((name, server)) => {
                    log!("serveur « {name} » : {server}");
                    app.server_edit = server.clone();
                    app.cfg.server = server;
                    app.cfg.server_name = name;
                    app.cfg.save();
                    app.screen = Screen::Login(LoginMode::Choice(0));
                }
                Err(e) => app.toast(format!("Serveur injoignable : {e}")),
            }
        });
    }

    fn login_done(&mut self, r: Result<(String, String), String>) {
        self.busy = false;
        match r {
            Ok((tok, name)) => {
                self.cfg.token = Some(tok);
                self.cfg.user = Some(name.clone());
                self.cfg.save();
                self.toast(format!("Bienvenue {name} !"));
                self.logged_in();
            }
            Err(e) => self.toast(e),
        }
    }

    fn start_quick_connect(&mut self) {
        self.busy = true;
        let api = Api::new(&self.cfg.server, None, &self.cfg.device_id);
        self.job(move || api.quick_connect_start(), |app, r| {
            app.busy = false;
            match r {
                Ok((code, secret)) if !code.is_empty() => app.screen = Screen::Login(LoginMode::Quick { code, secret, polling: false }),
                Ok(_) => app.toast("Connexion rapide indisponible"),
                Err(e) => app.toast(if e.contains("401") || e.contains("refusée") { "La connexion rapide est désactivée sur ce serveur.".into() } else { e }),
            }
        });
    }

    fn poll_quick_connect(&mut self) {
        let Screen::Login(LoginMode::Quick { secret, polling, .. }) = &mut self.screen else { return };
        if *polling { return; }
        *polling = true;
        let secret = secret.clone();
        let api = Api::new(&self.cfg.server, None, &self.cfg.device_id);
        let s2 = secret.clone();
        self.job(move || {
            std::thread::sleep(Duration::from_secs(2));
            match api.quick_connect_ready(&s2) {
                Ok(true) => Some(api.quick_connect_finish(&s2)),
                Ok(false) => None,
                Err(e) => Some(Err(e)),
            }
        }, move |app, r| {
            let Screen::Login(LoginMode::Quick { secret: cur, polling, .. }) = &mut app.screen else { return };
            if *cur != secret { return; }
            *polling = false;
            if let Some(r) = r { app.login_done(r); }
        });
    }

    fn password_login(&mut self, user: String, pass: String) {
        self.busy = true;
        let api = Api::new(&self.cfg.server, None, &self.cfg.device_id);
        self.job(move || api.login(&user, &pass), |app, r| app.login_done(r));
    }

    fn logout(&mut self) {
        if let Some(api) = self.api.take() { std::thread::spawn(move || api.logout()); }
        self.cfg.token = None;
        self.cfg.user = None;
        self.cfg.save();
        self.art = None;
        self.games.clear();
        self.loaded = false;
        self.screen = Screen::Login(LoginMode::Choice(0));
    }

    // ------------------------------------------------------------------ bibliothèque

    fn enter_home(&mut self) {
        self.screen = Screen::Home;
        self.refresh();
    }

    fn refresh(&mut self) {
        if self.loading { return; }
        self.loading = true;
        let api = self.api();
        self.job(move || api.library(), |app, r| {
            app.loading = false;
            match r {
                Ok((games, session, raw)) => {
                    let _ = std::fs::write(library_cache(), &raw);
                    if let Some(a) = &app.api { crate::es::sync(&games, a); }
                    app.set_games(games);
                    app.session = session;
                    app.loaded = true;
                    if let Some(id) = app.autoplay.take().filter(|_| matches!(app.screen, Screen::Home)) {
                        match app.games.iter().find(|g| g.id == id).cloned() {
                            Some(g) => app.launch(g),
                            None => app.toast(format!("Jeu introuvable : {id}")),
                        }
                    }
                }
                Err(e) if e.contains("identifiants") => { app.toast("Session expirée : reconnecte-toi."); app.logout(); }
                Err(e) => app.toast(e),
            }
        });
    }

    fn set_games(&mut self, mut games: Vec<Game>) {
        games.sort_by_key(|g| g.name.to_lowercase());
        let mut systems: Vec<String> = games.iter().map(|g| g.console().to_string()).collect();
        systems.sort_by_key(|s| s.to_lowercase());
        systems.dedup();
        let cur = self.tabs.get(self.tab).cloned().unwrap_or_else(|| self.cfg.last_tab.clone());
        self.tabs = std::iter::once("Tous".to_string()).chain(systems).collect();
        let want = if self.loaded { cur } else { self.cfg.last_tab.clone() };
        self.tab = self.tabs.iter().position(|t| *t == want).unwrap_or(0);
        self.games = games;
    }

    fn session_game(&self) -> Option<String> {
        self.session.as_ref().and_then(|s| s["recomp_id"].as_str().map(String::from))
    }

    /// Jeux de l'onglet courant (la partie en cours d'abord, dans « Tous »).
    fn list(&self) -> Vec<&Game> {
        let tab = &self.tabs[self.tab.min(self.tabs.len() - 1)];
        let mut v: Vec<&Game> = self.games.iter().filter(|g| tab == "Tous" || g.console() == tab).collect();
        if let Some(sid) = self.session_game() {
            if let Some(i) = v.iter().position(|g| g.id == sid) { let g = v.remove(i); v.insert(0, g); }
        }
        v
    }

    fn cur_sel(&self) -> usize {
        let n = self.list().len();
        self.sel.get(&self.tabs[self.tab]).copied().unwrap_or(0).min(n.saturating_sub(1))
    }

    fn game(&self, id: &str) -> Option<Game> { self.games.iter().find(|g| g.id == id).cloned() }

    // ------------------------------------------------------------------ lancement

    fn play_or_ask(&mut self, g: Game) {
        match self.session_game() {
            Some(sid) if sid != g.id => {
                let other = self.game(&sid).map(|x| x.name).unwrap_or(sid);
                self.dialog = Some(Dialog {
                    title: format!("Lancer {} ?", g.name),
                    text: format!("{other} est en cours : la lancer arrêtera cette partie."),
                    options: vec!["Lancer", "Annuler"], focus: 0, kind: DialogKind::PlayOver(g),
                });
            }
            _ => self.launch(g),
        }
    }

    fn launch(&mut self, game: Game) {
        let cancel = Arc::new(AtomicBool::new(false));
        log!("lancement de {} ({})", game.name, game.id);
        self.screen = Screen::Launch(Launch { game: game.clone(), msg: "Lancement…".into(), progress: 0.0, start: Instant::now(), cancel: cancel.clone() });
        let api = self.api();
        let (pad, res) = (self.cfg.pad.clone(), self.cfg.res.clone());
        let tx = self.tx.clone();
        let id = game.id.clone();
        std::thread::spawn(move || {
            let send = |f: Job| { let _ = tx.send(f); };
            let fail = |e: String| send(Box::new(move |app: &mut App| app.launch_failed(e)));
            let cur = match api.session() { Ok(c) => c, Err(e) => return fail(e) };
            let mut s = match cur {
                Some(c) if c["recomp_id"].as_str() == Some(&id) => c,
                _ => match api.play(&id, &pad, &res) { Ok(s) => s, Err(e) => return fail(e) },
            };
            let t0 = Instant::now();
            loop {
                if cancel.load(Ordering::Relaxed) { return; }
                let st = s["status"].as_str().unwrap_or("").to_string();
                if st == "ready" && s["url"].is_string() { break; }
                if st == "error" || st == "failed" { return fail(s["message"].as_str().unwrap_or("La partie n'a pas pu démarrer.").into()); }
                if t0.elapsed() > Duration::from_secs(300) { return fail("Le jeu met trop de temps à démarrer.".into()); }
                let msg = s["message"].as_str().filter(|m| !m.is_empty()).unwrap_or("Démarrage…").to_string();
                let p = s["progress"].as_f64().unwrap_or(0.0) as f32;
                send(Box::new(move |app: &mut App| {
                    if let Screen::Launch(l) = &mut app.screen {
                        let t = l.start.elapsed().as_secs_f32();
                        l.msg = msg;
                        l.progress = l.progress.max(85.0 * (1.0 - (-t / 25.0).exp())).max(p * 0.9);
                    }
                }));
                std::thread::sleep(Duration::from_secs(1));
                s = match api.session() { Ok(Some(s)) => s, Ok(None) => return fail("La partie s'est arrêtée.".into()), Err(e) => return fail(e) };
            }
            let url = api.stream_url(s["url"].as_str().unwrap_or(""));
            let prefix = url.split('?').next().unwrap_or("").trim_end_matches('/').to_string();
            let ice = api.ice_servers(&prefix).unwrap_or_else(|e| { log!("TURN indisponible ({e})"); vec!["stun:stun.l.google.com:19302".into()] });
            let sid = s["id"].as_str().unwrap_or("").to_string();
            if cancel.load(Ordering::Relaxed) { return; }
            send(Box::new(move |app: &mut App| app.launch_ready(prefix, ice, sid, s)));
        });
    }

    fn launch_failed(&mut self, e: String) {
        if let Screen::Launch(l) = &self.screen {
            let id = l.game.id.clone();
            self.toast(e);
            self.screen = Screen::Detail { id, focus: 0 };
            self.refresh();
        }
    }

    fn launch_ready(&mut self, prefix: String, ice: Vec<String>, sid: String, session: Value) {
        let Screen::Launch(l) = &self.screen else { return };
        let game = l.game.clone();
        self.session = Some(session);
        log!("partie prête ({sid})");
        let settings = Settings { resolution: self.cfg.res.clone(), fps: self.cfg.fps, bitrate_kbps: self.cfg.bitrate };
        let mut p = Player::new(&self.audio, prefix, ice, settings, game, sid, self.cfg.stats);
        p.direct = self.direct;
        self.last_session_poll = Instant::now();
        self.screen = Screen::Play(Box::new(p));
    }

    fn cancel_launch(&mut self) {
        let Screen::Launch(l) = &self.screen else { return };
        l.cancel.store(true, Ordering::Relaxed);
        let id = l.game.id.clone();
        let api = self.api();
        if self.direct { self.busy = true; self.job(move || api.stop(), |app, _| app.quit = true); return; }
        self.job(move || api.stop(), |app, _| app.refresh());
        self.session = None;
        self.screen = Screen::Detail { id, focus: 0 };
    }

    fn stop_session(&mut self) {
        let api = self.api();
        self.session = None;
        self.job(move || api.stop(), |app, _| { app.toast("Partie arrêtée"); app.refresh(); });
    }

    fn leave_player(&mut self, stop: bool) {
        if let Screen::Play(p) = &mut self.screen {
            p.close();
            self.cfg.stats = p.stats;
        }
        let id = if let Screen::Play(p) = &self.screen { p.game.id.clone() } else { String::new() };
        if self.direct {
            // retour à EmulationStation (après avoir arrêté la partie si demandé)
            self.screen = Screen::Home;
            self.cfg.save();
            if stop { self.busy = true; let api = self.api(); self.job(move || api.stop(), |app, _| app.quit = true); } else { self.quit = true; }
            return;
        }
        self.screen = Screen::Home;
        if stop { self.stop_session(); } else { self.refresh(); }
        // reste sur le jeu qu'on vient de quitter
        if let Some(i) = self.list().iter().position(|g| g.id == id) { let t = self.tabs[self.tab].clone(); self.sel.insert(t, i); }
    }

    // ------------------------------------------------------------------ boucle

    /// Événement brut : en jeu (menu fermé), il part aux manettes du serveur.
    pub fn raw_event(&mut self, ev: &Event, names: &HashMap<u32, String>) -> bool {
        if let Screen::Play(p) = &mut self.screen {
            if p.menu.is_none() && self.dialog.is_none() { p.event(ev, names); return true; }
        }
        false
    }

    pub fn typed(&mut self, text: &str) {
        if let Some((o, _)) = &mut self.osk { o.typed(text); }
    }

    pub fn text_mode(&self) -> bool { self.osk.is_some() }

    /// Ouvre le menu pause (tests scriptés).
    pub fn open_game_menu(&mut self) { if let Screen::Play(p) = &mut self.screen { p.open_menu(); } }

    pub fn in_game(&self) -> bool { matches!(&self.screen, Screen::Play(p) if p.menu.is_none()) }

    pub fn update(&mut self, g: &mut Gfx) {
        while let Ok(f) = self.rx.try_recv() { f(self); }
        if let Some(a) = &mut self.art { a.poll(g); }
        if let Some((_, t)) = &self.toast { if t.elapsed() > Duration::from_secs(4) { self.toast = None; } }
        if matches!(self.screen, Screen::Login(LoginMode::Quick { .. })) { self.poll_quick_connect(); }
        let mut leave = None;
        if let Screen::Play(p) = &mut self.screen {
            p.update();
            if let Some(e) = p.fatal() { leave = Some(e); }
        }
        if let Some(e) = leave { self.toast(e); self.leave_player(false); }
        // la partie peut finir côté serveur (le jeu quitté, arrêtée depuis un autre écran)
        if let Screen::Play(p) = &self.screen {
            if self.last_session_poll.elapsed() > Duration::from_secs(5) {
                self.last_session_poll = Instant::now();
                let (api, sid) = (self.api(), p.session_id.clone());
                self.job(move || api.session(), move |app, r| {
                    let Screen::Play(p) = &app.screen else { return };
                    if p.session_id != sid { return; }
                    if let Ok(cur) = r {
                        if cur.as_ref().and_then(|s| s["id"].as_str()) != Some(sid.as_str()) {
                            app.toast("La partie est terminée.");
                            app.leave_player(false);
                        }
                    }
                });
            }
        }
        let target = self.cur_sel() as f32;
        self.anim += (target - self.anim) * 0.22;
        if (target - self.anim).abs() < 0.002 { self.anim = target; }
    }

    pub fn nav(&mut self, n: Nav) {
        if let Some((o, target)) = &mut self.osk {
            let target = *target;
            match o.nav(n) {
                OskResult::None => {}
                OskResult::Cancel => self.osk = None,
                OskResult::Done(text) => {
                    self.osk = None;
                    match target {
                        OskTarget::Server => { self.server_edit = text; self.check_server(); }
                        OskTarget::User => if let Screen::Login(LoginMode::Password { user, focus, .. }) = &mut self.screen { *user = text; *focus = 1; },
                        OskTarget::Pass => if let Screen::Login(LoginMode::Password { pass, focus, .. }) = &mut self.screen { *pass = text; *focus = 2; },
                    }
                }
            }
            return;
        }
        if let Some(d) = &mut self.dialog {
            match n {
                Nav::Left | Nav::Up => d.focus = (d.focus + d.options.len() - 1) % d.options.len(),
                Nav::Right | Nav::Down => d.focus = (d.focus + 1) % d.options.len(),
                Nav::Back => self.dialog = None,
                Nav::Accept => {
                    let d = self.dialog.take().unwrap();
                    if d.focus == 0 {
                        match d.kind {
                            DialogKind::QuitApp => self.quit = true,
                            DialogKind::PlayOver(g) => self.launch(g),
                            DialogKind::Logout => self.logout(),
                            DialogKind::StopSession => { self.stop_session(); }
                        }
                    }
                }
                _ => {}
            }
            return;
        }
        if self.busy { return; }
        let quit_dialog = || Dialog { title: "Quitter JellyGames ?".into(), text: "Une partie en cours continue sur le serveur.".into(),
            options: vec!["Quitter", "Annuler"], focus: 1, kind: DialogKind::QuitApp };
        let session_game = self.session_game();
        match &mut self.screen {
            Screen::Setup { focus } => match n {
                Nav::Up | Nav::Down => *focus = 1 - *focus,
                Nav::Accept if *focus == 0 => self.osk = Some((Osk::new("Adresse du serveur Jellyfin", &self.server_edit, false), OskTarget::Server)),
                Nav::Accept | Nav::Start => self.check_server(),
                Nav::Back => self.dialog = Some(quit_dialog()),
                _ => {}
            },
            Screen::Login(mode) => match mode {
                LoginMode::Choice(f) => match n {
                    Nav::Up => *f = (*f + 2) % 3,
                    Nav::Down => *f = (*f + 1) % 3,
                    Nav::Accept => match *f {
                        0 => self.start_quick_connect(),
                        1 => *mode = LoginMode::Password { user: self.cfg.user.clone().unwrap_or_default(), pass: String::new(), focus: 0 },
                        _ => self.screen = Screen::Setup { focus: 0 },
                    },
                    Nav::Back => self.screen = Screen::Setup { focus: 0 },
                    _ => {}
                },
                LoginMode::Quick { .. } => if n == Nav::Back { *mode = LoginMode::Choice(0); },
                LoginMode::Password { user, pass, focus } => match n {
                    Nav::Up => *focus = (*focus + 2) % 3,
                    Nav::Down => *focus = (*focus + 1) % 3,
                    Nav::Accept => match *focus {
                        0 => self.osk = Some((Osk::new("Nom d'utilisateur", user, false), OskTarget::User)),
                        1 => self.osk = Some((Osk::new("Mot de passe", pass, true), OskTarget::Pass)),
                        _ => { let (u, p) = (user.clone(), pass.clone()); self.password_login(u, p); }
                    },
                    Nav::Start => { let (u, p) = (user.clone(), pass.clone()); self.password_login(u, p); }
                    Nav::Back => *mode = LoginMode::Choice(1),
                    _ => {}
                },
            },
            Screen::Home => {
                let n_items = self.list().len();
                let tab = self.tabs[self.tab].clone();
                let cur = self.cur_sel();
                match n {
                    Nav::Left if n_items > 0 => { self.sel.insert(tab, (cur + n_items - 1) % n_items); if cur == 0 { self.anim = n_items as f32; } }
                    Nav::Right if n_items > 0 => { self.sel.insert(tab, (cur + 1) % n_items); if cur + 1 == n_items { self.anim = -1.0; } }
                    Nav::L | Nav::Up => self.switch_tab(-1),
                    Nav::R | Nav::Down => self.switch_tab(1),
                    Nav::Accept => if let Some(g) = self.list().get(cur) { self.screen = Screen::Detail { id: g.id.clone(), focus: 0 }; },
                    Nav::X => if let Some(g) = self.session_game().and_then(|id| self.game(&id)) { self.launch(g); },
                    Nav::Y => self.refresh(),
                    Nav::Start => self.screen = Screen::Settings { focus: 0 },
                    Nav::Back | Nav::Home => self.dialog = Some(quit_dialog()),
                    _ => {}
                }
            }
            Screen::Detail { id, focus } => {
                let running = session_game.as_deref() == Some(id.as_str());
                let count = if running { 2 } else { 1 };
                match n {
                    Nav::Left => *focus = (*focus + count - 1) % count,
                    Nav::Right => *focus = (*focus + 1) % count,
                    Nav::Back => self.screen = Screen::Home,
                    Nav::Accept => {
                        let (id, f) = (id.clone(), *focus);
                        if f == 1 {
                            self.dialog = Some(Dialog { title: "Arrêter la partie ?".into(), text: "Ta progression non sauvegardée dans le jeu sera perdue.".into(),
                                options: vec!["Arrêter", "Annuler"], focus: 1, kind: DialogKind::StopSession });
                        } else if let Some(g) = self.game(&id) { self.play_or_ask(g); }
                    }
                    _ => {}
                }
            }
            Screen::Launch(_) => if n == Nav::Back { self.cancel_launch(); },
            Screen::Play(p) => match p.menu_nav(n) {
                player::Action::Stop => self.leave_player(true),
                player::Action::Leave => self.leave_player(false),
                player::Action::None => {}
            },
            Screen::Settings { focus } => {
                const N: usize = 9;
                let dir = match n { Nav::Left => -1, Nav::Right | Nav::Accept => 1, _ => 0 };
                match n {
                    Nav::Up => *focus = (*focus + N - 1) % N,
                    Nav::Down => *focus = (*focus + 1) % N,
                    Nav::Back | Nav::Start => { self.cfg.save(); self.screen = Screen::Home; }
                    _ if dir != 0 => {
                        let f = *focus;
                        let c = &mut self.cfg;
                        match f {
                            0 => { let r = cycle(&QUALITIES.map(|q| q.0), c.res.as_str(), dir); c.res = r.into(); }
                            1 => c.bitrate = cycle(&BITRATES, c.bitrate, dir),
                            2 => c.fps = if c.fps == 60 { 30 } else { 60 },
                            3 => { let p = cycle(&PADS.map(|p| p.0), c.pad.as_str(), dir); c.pad = p.into(); }
                            4 => c.swap_ab = !c.swap_ab,
                            5 => c.stats = !c.stats,
                            6 if n == Nav::Accept => {
                                let _ = std::fs::remove_dir_all(crate::config::dir().join("cache"));
                                if let Some(api) = &self.api { self.art = Some(Art::new(api.clone())); }
                                self.toast("Images effacées : elles seront rechargées");
                            }
                            7 if n == Nav::Accept => self.dialog = Some(Dialog { title: "Se déconnecter ?".into(),
                                text: format!("Tu devras te reconnecter à {}.", self.cfg.server_name), options: vec!["Se déconnecter", "Annuler"], focus: 1, kind: DialogKind::Logout }),
                            8 if n == Nav::Accept => self.dialog = Some(quit_dialog()),
                            _ => {}
                        }
                        self.cfg.save();
                    }
                    _ => {}
                }
            }
        }
    }

    fn switch_tab(&mut self, d: i32) {
        let n = self.tabs.len() as i32;
        self.tab = ((self.tab as i32 + d).rem_euclid(n)) as usize;
        self.anim = self.cur_sel() as f32;
        self.cfg.last_tab = self.tabs[self.tab].clone();
    }

    // ------------------------------------------------------------------ dessin

    fn t(&self) -> f32 { self.t0.elapsed().as_secs_f32() }

    fn backdrop(&mut self, g: &mut Gfx, game: Option<&Game>, dim: u8) {
        g.fill(0, 0, ui::W, ui::H, ui::BG);
        if let (Some(gm), Some(art)) = (game, self.art.as_mut()) {
            if let Some(t) = art.get(gm, Kind::Backdrop) { g.image(t, 0, 0, ui::W, ui::H, 255); }
        }
        g.fill(0, 0, ui::W, ui::H, rgba(10, 10, 18, dim));
        for i in 0..12 { g.fill(0, ui::H - 160 + i * 14, ui::W, 14, rgba(8, 8, 14, (i * 12) as u8)); }
    }

    fn brand(&self, g: &mut Gfx, x: i32, y: i32, size: f32) {
        let w = g.text("Jelly", Font::Bold, size, ui::WHITE, x, y, Align::Left);
        g.text("Games", Font::Bold, size, ui::ACCENT2, x + w - 1, y, Align::Left);
    }

    fn button(g: &mut Gfx, label: &str, x: i32, y: i32, w: i32, on: bool) {
        g.round(x, y, w, 40, 20, if on { ui::WHITE } else { rgba(255, 255, 255, 34) });
        g.text(label, Font::Bold, 15.0, if on { rgba(20, 20, 28, 255) } else { ui::WHITE }, x + w / 2, y + 10, Align::Center);
    }

    fn field(g: &mut Gfx, label: &str, value: &str, x: i32, y: i32, w: i32, on: bool) {
        g.text(label, Font::Regular, 13.0, ui::DIM, x + 4, y, Align::Left);
        g.round(x, y + 20, w, 40, 10, if on { rgba(255, 255, 255, 60) } else { rgba(0, 0, 0, 90) });
        if on { g.ring(x, y + 20, w, 40, 10, 2, ui::WHITE); }
        let v = g.ellipsize(value, Font::Regular, 16.0, (w - 28) as f32);
        g.text(&v, Font::Regular, 16.0, ui::WHITE, x + 14, y + 29, Align::Left);
    }

    pub fn draw(&mut self, g: &mut Gfx) {
        let t = self.t();
        match &self.screen {
            Screen::Setup { .. } => self.draw_setup(g),
            Screen::Login(_) => self.draw_login(g),
            Screen::Home => self.draw_home(g),
            Screen::Detail { .. } => self.draw_detail(g),
            Screen::Launch(_) => self.draw_launch(g),
            Screen::Settings { .. } => self.draw_settings(g),
            Screen::Play(_) => {}
        }
        if let Screen::Play(p) = &mut self.screen { p.draw(g, t); }
        if self.busy { g.fill(0, 0, ui::W, ui::H, rgba(0, 0, 0, 90)); g.spinner(ui::W / 2, ui::H / 2, 18, t); }
        if let Some(d) = &self.dialog {
            g.fill(0, 0, ui::W, ui::H, rgba(0, 0, 0, 160));
            let (pw, ph) = (440, 170);
            let (px, py) = ((ui::W - pw) / 2, (ui::H - ph) / 2);
            g.round(px, py, pw, ph, 18, rgba(34, 36, 48, 245));
            g.text(&d.title, Font::Bold, 18.0, ui::WHITE, px + 22, py + 18, Align::Left);
            g.text_wrap(&d.text, Font::Regular, 14.0, ui::DIM, px + 22, py + 50, (pw - 44) as u32, 3, Align::Left);
            let bw = (pw - 44 - 12 * (d.options.len() as i32 - 1)) / d.options.len() as i32;
            for (i, o) in d.options.iter().enumerate() {
                Self::button(g, o, px + 22 + i as i32 * (bw + 12), py + ph - 58, bw, i == d.focus);
            }
        }
        if let Some((o, _)) = &self.osk { o.draw(g); }
        if let Some((m, _)) = &self.toast {
            let w = (g.measure(m, Font::Regular, 14.0) as i32 + 36).min(ui::W - 40);
            let y = if self.in_game() { 20 } else { ui::H - 84 };
            g.round((ui::W - w) / 2, y, w, 34, 17, rgba(20, 20, 28, 235));
            let s = g.ellipsize(m, Font::Regular, 14.0, (w - 30) as f32);
            g.text(&s, Font::Regular, 14.0, ui::WHITE, ui::W / 2, y + 7, Align::Center);
        }
    }

    fn draw_setup(&mut self, g: &mut Gfx) {
        let Screen::Setup { focus } = self.screen else { return };
        self.backdrop(g, None, 0);
        self.brand(g, ui::W / 2 - 92, 50, 40.0);
        g.text("Tes jeux Jellyfin, en streaming sur ta console", Font::Regular, 15.0, ui::DIM, ui::W / 2, 108, Align::Center);
        g.round(60, 150, 520, 220, 18, rgba(255, 255, 255, 16));
        let server = self.server_edit.clone();
        Self::field(g, "Adresse du serveur Jellyfin", &server, 90, 172, 460, focus == 0);
        g.text("Exemple : http://192.168.1.10:8096 ou https://jellyfin.exemple.fr", Font::Regular, 12.0, ui::FAINT, 94, 240, Align::Left);
        Self::button(g, "Continuer", 220, 300, 200, focus == 1);
        g.hints(&[("A", if focus == 0 { "Modifier" } else { "Continuer" }), ("B", "Quitter")]);
    }

    fn draw_login(&mut self, g: &mut Gfx) {
        self.backdrop(g, None, 0);
        let t = self.t();
        let name = if self.cfg.server_name.is_empty() { self.cfg.server.clone() } else { self.cfg.server_name.clone() };
        self.brand(g, 24, 18, 22.0);
        g.text(&name, Font::Regular, 14.0, ui::DIM, ui::W - 24, 24, Align::Right);
        let Screen::Login(mode) = &self.screen else { return };
        match mode {
            LoginMode::Choice(f) => {
                g.text("Connexion", Font::Bold, 26.0, ui::WHITE, ui::W / 2, 110, Align::Center);
                let items = ["Connexion rapide (code)", "Nom d'utilisateur et mot de passe", "Changer de serveur"];
                for (i, it) in items.iter().enumerate() { Self::button(g, it, 140, 170 + i as i32 * 56, 360, i == *f); }
                g.text("Connexion rapide : un code s'affiche, valide-le dans Jellyfin sur ton téléphone.", Font::Regular, 12.0, ui::FAINT, ui::W / 2, 350, Align::Center);
                g.hints(&[("A", "Choisir"), ("B", "Retour")]);
            }
            LoginMode::Quick { code, .. } => {
                g.text("Connexion rapide", Font::Bold, 24.0, ui::WHITE, ui::W / 2, 80, Align::Center);
                g.round(150, 130, 340, 100, 20, rgba(255, 255, 255, 22));
                let spaced: String = code.chars().map(|c| c.to_string()).collect::<Vec<_>>().join(" ");
                g.text(&spaced, Font::Bold, 52.0, ui::WHITE, ui::W / 2, 146, Align::Center);
                g.text_wrap("Dans Jellyfin (téléphone ou PC) : ton profil › Connexion rapide, puis entre ce code.",
                    Font::Regular, 15.0, ui::DIM, 90, 256, 460, 3, Align::Left);
                g.spinner(ui::W / 2 - 70, 345, 9, t);
                g.text("En attente…", Font::Regular, 14.0, ui::DIM, ui::W / 2 - 52, 336, Align::Left);
                g.hints(&[("B", "Retour")]);
            }
            LoginMode::Password { user, pass, focus } => {
                g.text("Connexion", Font::Bold, 24.0, ui::WHITE, ui::W / 2, 70, Align::Center);
                Self::field(g, "Nom d'utilisateur", user, 110, 120, 420, *focus == 0);
                Self::field(g, "Mot de passe", &"•".repeat(pass.chars().count()), 110, 200, 420, *focus == 1);
                Self::button(g, "Se connecter", 220, 300, 200, *focus == 2);
                g.hints(&[("A", "Modifier / valider"), ("START", "Se connecter"), ("B", "Retour")]);
            }
        }
    }

    fn draw_home(&mut self, g: &mut Gfx) {
        let list: Vec<Game> = self.list().into_iter().cloned().collect();
        let sel = self.cur_sel();
        let cur = list.get(sel).cloned();
        self.backdrop(g, cur.as_ref(), 150);
        // en-tête
        self.brand(g, 18, 10, 20.0);
        let clock = {
            let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
            let local = now as i64 + utc_offset();
            format!("{:02}:{:02}", (local / 3600).rem_euclid(24), (local / 60).rem_euclid(60))
        };
        let user = self.cfg.user.clone().unwrap_or_default();
        g.text(&format!("{user}   {clock}"), Font::Regular, 14.0, ui::DIM, ui::W - 18, 13, Align::Right);
        // onglets des consoles
        let mut xs = Vec::new();
        let mut x = 0;
        for tname in &self.tabs {
            let w = g.measure(tname, Font::Bold, 13.0) as i32 + 24;
            xs.push((x, w));
            x += w + 6;
        }
        let total = x;
        let (sx, sw) = xs[self.tab];
        let off = (sx + sw / 2 - ui::W / 2).clamp(0, (total - ui::W + 36).max(0)) - 18;
        for (i, tname) in self.tabs.clone().iter().enumerate() {
            let (tx, tw) = xs[i];
            let x = tx - off;
            if x + tw < 0 || x > ui::W { continue; }
            let on = i == self.tab;
            if on { g.round(x, 42, tw, 26, 13, ui::WHITE); }
            g.text(tname, Font::Bold, 13.0, if on { rgba(20, 20, 28, 255) } else { ui::DIM }, x + tw / 2, 46, Align::Center);
        }
        if list.is_empty() {
            if self.loading || !self.loaded { g.spinner(ui::W / 2, 220, 18, self.t()); }
            else { g.text("Aucun jeu ici", Font::Regular, 16.0, ui::DIM, ui::W / 2, 210, Align::Center); }
            g.hints(&[("Y", "Actualiser"), ("START", "Réglages"), ("B", "Quitter")]);
            return;
        }
        // carrousel d'affiches
        let running = self.session_game();
        let (bw, bh, sw_, sh, gap) = (150.0, 225.0, 104.0, 156.0, 126.0);
        let cy = 200.0;
        let lo = (self.anim.floor() as i32 - 3).max(0);
        let hi = (self.anim.ceil() as i32 + 3).min(list.len() as i32 - 1);
        let mut order: Vec<i32> = (lo..=hi).collect();
        order.sort_by(|a, b| (*b as f32 - self.anim).abs().partial_cmp(&(*a as f32 - self.anim).abs()).unwrap());
        for i in order {
            let gm = &list[i as usize];
            let d = i as f32 - self.anim;
            let k = d.abs().min(1.0);
            let (w, h) = (bw + (sw_ - bw) * k, bh + (sh - bh) * k);
            let cx = ui::W as f32 / 2.0 + d * gap + d.signum() * k * 22.0;
            let (x, y) = ((cx - w / 2.0) as i32, (cy - h / 2.0) as i32);
            let (w, h) = (w as i32, h as i32);
            if x + w < 0 || x > ui::W { continue; }
            let alpha = (255.0 - 95.0 * k) as u8;
            if i as usize == sel { g.round(x - 5, y - 5, w + 10, h + 10, 12, rgba(255, 255, 255, 235)); }
            let has = self.art.as_mut().and_then(|a| a.get(gm, Kind::Poster(150, 225))).is_some();
            if has {
                let art = self.art.as_mut().unwrap();
                let tex = art.get(gm, Kind::Poster(150, 225)).unwrap();
                g.image(tex, x, y, w, h, 255);
                if alpha < 255 { g.fill(x, y, w, h, rgba(10, 10, 18, 255 - alpha)); }
            } else {
                g.round(x, y, w, h, 8, rgba(60, 56, 90, alpha));
                g.text_wrap(&gm.name, Font::Bold, 14.0, rgba(255, 255, 255, alpha), x + 10, y + h / 2 - 20, (w - 20) as u32, 3, Align::Left);
            }
            if running.as_deref() == Some(gm.id.as_str()) {
                g.round(x + 6, y + 6, 78, 20, 10, ui::ACCENT);
                g.text("EN COURS", Font::Bold, 11.0, ui::WHITE, x + 45, y + 9, Align::Center);
            }
        }
        // infos du jeu choisi
        if let Some(gm) = &cur {
            let name = g.ellipsize(&gm.name, Font::Bold, 21.0, 580.0);
            g.text(&name, Font::Bold, 21.0, ui::WHITE, ui::W / 2, 328, Align::Center);
            let meta = g.ellipsize(&gm.meta(), Font::Regular, 13.0, 580.0);
            g.text(&meta, Font::Regular, 13.0, ui::DIM, ui::W / 2, 358, Align::Center);
            if !gm.description.is_empty() {
                g.text_wrap(&gm.description, Font::Regular, 13.0, ui::FAINT, 50, 382, 540, 2, Align::Left);
            }
            g.text(&format!("{} / {}", sel + 1, list.len()), Font::Regular, 11.0, ui::FAINT, ui::W - 18, 80, Align::Right);
        }
        let mut hints = vec![("A", "Ouvrir")];
        if running.is_some() { hints.push(("X", "Reprendre")); }
        hints.extend([("L/R", "Console"), ("START", "Réglages"), ("B", "Quitter")]);
        g.hints(&hints);
    }

    fn draw_detail(&mut self, g: &mut Gfx) {
        let Screen::Detail { id, focus } = &self.screen else { return };
        let (id, focus) = (id.clone(), *focus);
        let Some(gm) = self.game(&id) else { self.screen = Screen::Home; return };
        self.backdrop(g, Some(&gm), 170);
        let running = self.session_game().as_deref() == Some(id.as_str());
        if let Some(art) = self.art.as_mut() {
            if let Some(t) = art.get(&gm, Kind::Poster(150, 225)) { g.image(t, 28, 40, 150, 225, 255); }
            else { g.round(28, 40, 150, 225, 8, rgba(60, 56, 90, 255)); }
        }
        let x = 200;
        let mut y = 40;
        let logo = self.art.as_mut().and_then(|a| if Art::has(&gm, Kind::Logo(400, 90)) { a.get(&gm, Kind::Logo(400, 90)) } else { None });
        if let Some(t) = logo {
            let s = (300.0 / t.w as f32).min(70.0 / t.h as f32);
            let (w, h) = ((t.w as f32 * s) as i32, (t.h as f32 * s) as i32);
            g.image(t, x, y, w, h, 255);
            y += h + 10;
        } else {
            let (_, h) = g.text_wrap(&gm.name, Font::Bold, 23.0, ui::WHITE, x, y, 410, 2, Align::Left);
            y += h + 6;
        }
        let meta = g.ellipsize(&gm.meta(), Font::Regular, 14.0, 420.0);
        g.text(&meta, Font::Regular, 14.0, ui::DIM, x, y, Align::Left);
        y += 26;
        if running { g.text("Partie en cours", Font::Bold, 14.0, ui::ACCENT2, x, y, Align::Left); y += 24; }
        let lines = ((372 - y) / g.line_height(Font::Regular, 14.0)).max(1) as u32;
        g.text_wrap(&gm.description, Font::Regular, 14.0, rgba(255, 255, 255, 200), x, y, 410, lines, Align::Left);
        let labels: Vec<&str> = if running { vec!["Reprendre", "Arrêter la partie"] } else { vec!["Jouer"] };
        for (i, l) in labels.iter().enumerate() { Self::button(g, l, x + i as i32 * 200, 390, 186, i == focus); }
        g.hints(&[("A", "Choisir"), ("B", "Retour")]);
    }

    fn draw_launch(&mut self, g: &mut Gfx) {
        let t = self.t();
        let Screen::Launch(l) = &self.screen else { return };
        let (game, msg, prog, secs) = (l.game.clone(), l.msg.clone(), l.progress, l.start.elapsed().as_secs());
        self.backdrop(g, Some(&game), 150);
        if let Some(art) = self.art.as_mut() {
            if let Some(tex) = art.get(&game, Kind::Poster(150, 225)) { g.image(tex, ui::W / 2 - 60, 50, 120, 180, 255); }
        }
        g.text(&g.ellipsize(&game.name, Font::Bold, 21.0, 560.0), Font::Bold, 21.0, ui::WHITE, ui::W / 2, 250, Align::Center);
        g.text(&msg, Font::Regular, 15.0, ui::DIM, ui::W / 2, 284, Align::Center);
        g.round(140, 322, 360, 8, 4, rgba(255, 255, 255, 40));
        g.round(140, 322, ((360.0 * prog / 100.0) as i32).max(8), 8, 4, ui::ACCENT2);
        g.spinner(ui::W / 2, 370, 10, t);
        if secs > 20 { g.text("Le premier lancement d'un jeu peut prendre quelques minutes.", Font::Regular, 12.0, ui::FAINT, ui::W / 2, 398, Align::Center); }
        g.hints(&[("B", "Annuler")]);
    }

    fn draw_settings(&mut self, g: &mut Gfx) {
        let Screen::Settings { focus } = self.screen else { return };
        self.backdrop(g, None, 0);
        g.text("Réglages", Font::Bold, 22.0, ui::WHITE, 30, 16, Align::Left);
        let c = &self.cfg;
        let rows: Vec<(String, String)> = vec![
            ("Qualité du stream".into(), QUALITIES.iter().find(|q| q.0 == c.res).map(|q| q.1).unwrap_or(&c.res).to_string()),
            ("Débit vidéo".into(), if c.bitrate == 0 { "Automatique".into() } else { format!("{} Mbit/s", c.bitrate / 1000) }),
            ("Images par seconde".into(), c.fps.to_string()),
            ("Manette vue par le jeu".into(), PADS.iter().find(|p| p.0 == c.pad).map(|p| p.1).unwrap_or(&c.pad).to_string()),
            ("Bouton « valider »".into(), if c.swap_ab { "A à droite (Nintendo)".into() } else { "A en bas (Xbox)".into() }),
            ("Statistiques en jeu".into(), if c.stats { "Oui".into() } else { "Non".into() }),
            ("Effacer les images en cache".into(), String::new()),
            ("Se déconnecter".into(), String::new()),
            ("Quitter JellyGames".into(), String::new()),
        ];
        for (i, (l, v)) in rows.iter().enumerate() {
            let y = 56 + i as i32 * 38;
            let on = i == focus;
            if on { g.round(20, y, ui::W - 40, 34, 10, ui::WHITE); }
            let col = if on { rgba(20, 20, 28, 255) } else { ui::WHITE };
            g.text(l, Font::Bold, 14.0, col, 36, y + 8, Align::Left);
            if !v.is_empty() {
                let vv = if on { format!("‹  {v}  ›") } else { v.clone() };
                g.text(&vv, Font::Regular, 14.0, if on { col } else { ui::DIM }, ui::W - 36, y + 8, Align::Right);
            }
        }
        let info = format!("{} · {} · JellyGames R36S {}", self.cfg.server_name, self.cfg.user.clone().unwrap_or_default(), api::VERSION);
        g.text(&info, Font::Regular, 11.0, ui::FAINT, ui::W / 2, 404, Align::Center);
        g.text("Qualité et débit s'appliquent à la prochaine partie lancée.", Font::Regular, 11.0, ui::FAINT, ui::W / 2, 422, Align::Center);
        g.hints(&[("‹ ›", "Changer"), ("A", "Choisir"), ("B", "Retour")]);
    }
}

/// Décalage horaire local (secondes), lu une fois via /etc/localtime n'étant pas trivial à
/// interpréter sans dépendance : on prend TZ si c'est un décalage simple, sinon `date +%z`.
fn utc_offset() -> i64 {
    use std::sync::OnceLock;
    static OFF: OnceLock<i64> = OnceLock::new();
    *OFF.get_or_init(|| {
        let out = std::process::Command::new("date").arg("+%z").output().ok().and_then(|o| String::from_utf8(o.stdout).ok()).unwrap_or_default();
        let s = out.trim();
        if s.len() == 5 {
            let sign = if s.starts_with('-') { -1 } else { 1 };
            let h: i64 = s[1..3].parse().unwrap_or(0);
            let m: i64 = s[3..5].parse().unwrap_or(0);
            sign * (h * 3600 + m * 60)
        } else { 0 }
    })
}
