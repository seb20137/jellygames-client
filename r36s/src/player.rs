//! L'écran de jeu : vidéo, son, manettes vers le serveur, menu pause.
use crate::api::Game;
use crate::audio;
use crate::input::Nav;
use crate::pad::{self, Pad};
use crate::stream::{Settings, Stream};
use crate::ui::{self, Align, Font, Gfx, Tex, rgba};
use crate::log;
use sdl2::audio::AudioDevice;
use sdl2::event::Event;
use sdl2::keyboard::Keycode;
use std::collections::HashMap;
use std::sync::atomic::Ordering;
use std::time::{Duration, Instant};

pub enum Action { None, Stop, Leave }

const KEYBOARD: u32 = u32::MAX;

pub struct Player {
    pub stream: Stream,
    pub game: Game,
    pub session_id: String,
    pads: HashMap<u32, Pad>,
    tex: Option<Tex>,
    _audio: Option<AudioDevice<audio::Output>>,
    pub menu: Option<usize>,
    started: Instant,
    first_frame: Option<Instant>,
    pub stats: bool,
    fps: (u64, Instant, f32),
    /// Lancé depuis EmulationStation : « retour » ramène à la console, pas à l'accueil.
    pub direct: bool,
}

impl Player {
    pub fn new(audio_sys: &sdl2::AudioSubsystem, prefix: String, ice: Vec<String>, settings: Settings, game: Game, session_id: String, stats: bool) -> Player {
        let mut stream = Stream::new(prefix, ice, settings);
        stream.start();
        let spec = sdl2::audio::AudioSpecDesired { freq: Some(audio::RATE), channels: Some(2), samples: Some(512) };
        let ring = stream.audio.clone();
        let dev = match audio_sys.open_playback(None, &spec, |_| audio::Output { ring, volume: 1.0 }) {
            Ok(d) => { d.resume(); Some(d) }
            Err(e) => { log!("son indisponible : {e}"); None }
        };
        Player { stream, game, session_id, pads: HashMap::new(), tex: None, _audio: dev, menu: None, started: Instant::now(),
            first_frame: None, stats, fps: (0, Instant::now(), 0.0), direct: false }
    }

    /// Événement brut (menu fermé) : manettes et clavier vers le jeu.
    pub fn event(&mut self, ev: &Event, names: &HashMap<u32, String>) {
        let name = |id: &u32| names.get(id).cloned().unwrap_or_else(|| "Manette".into());
        match ev {
            Event::ControllerButtonDown { which, button, .. } | Event::ControllerButtonUp { which, button, .. } => {
                let down = matches!(ev, Event::ControllerButtonDown { .. });
                let p = self.pads.entry(*which).or_insert_with(|| Pad::new(&name(which)));
                if let Some(i) = pad::button_index(*button) { p.set_button(i, down); }
                if *button == sdl2::controller::Button::Guide && down { self.open_menu(); }
            }
            Event::ControllerAxisMotion { which, axis, value, .. } => {
                let p = self.pads.entry(*which).or_insert_with(|| Pad::new(&name(which)));
                p.set_axis(*axis, *value);
            }
            Event::ControllerDeviceRemoved { which, .. } => {
                if let Some(mut p) = self.pads.remove(which) {
                    let mut out = Vec::new();
                    p.release(&mut out);
                    if let Some(i) = p.index { out.push(format!("js,d,{i}")); }
                    for m in out { self.stream.send(&m); }
                }
            }
            Event::KeyDown { keycode: Some(Keycode::Escape), repeat: false, .. } => self.open_menu(),
            Event::KeyDown { keycode: Some(k), repeat: false, .. } | Event::KeyUp { keycode: Some(k), repeat: false, .. } => {
                let down = matches!(ev, Event::KeyDown { .. });
                let p = self.pads.entry(KEYBOARD).or_insert_with(|| Pad::new("Clavier"));
                if let Some(i) = pad::key_index(*k) { p.set_button(i, down); }
                let v = if down { 1.0 } else { 0.0 };
                match *k {
                    Keycode::W | Keycode::Z => p.set_stick_key(1, -v),
                    Keycode::S => p.set_stick_key(1, v),
                    Keycode::A => p.set_stick_key(0, -v),
                    Keycode::D => p.set_stick_key(0, v),
                    _ => {}
                }
            }
            _ => {}
        }
    }

    pub fn open_menu(&mut self) {
        if self.menu.is_some() { return; }
        let mut out = Vec::new();
        for p in self.pads.values_mut() { p.release(&mut out); }
        for m in out { self.stream.send(&m); }
        self.menu = Some(0);
    }

    fn items(&self) -> Vec<String> {
        vec!["Reprendre".into(), "Reconnecter le stream".into(),
            format!("Statistiques : {}", if self.stats { "affichées" } else { "masquées" }),
            "Arrêter la partie".into(), if self.direct { "Retour à la console (la partie continue)".into() } else { "Retour à l'accueil (la partie continue)".into() }]
    }

    pub fn menu_nav(&mut self, n: Nav) -> Action {
        let Some(sel) = self.menu else { return Action::None };
        let count = self.items().len();
        match n {
            Nav::Up => self.menu = Some((sel + count - 1) % count),
            Nav::Down => self.menu = Some((sel + 1) % count),
            Nav::Back | Nav::Start | Nav::Home => self.menu = None,
            Nav::Accept => match sel {
                0 => self.menu = None,
                1 => { self.menu = None; self.stream.reconnect(); self.first_frame = None; self.started = Instant::now(); }
                2 => self.stats = !self.stats,
                3 => return Action::Stop,
                _ => return Action::Leave,
            },
            _ => {}
        }
        Action::None
    }

    pub fn update(&mut self) {
        self.stream.poll();
        let mut out = Vec::new();
        let ready = self.stream.channel_ready();
        if ready && std::mem::take(&mut self.stream.channel_reopened) {
            for p in self.pads.values_mut() { p.reconnect(&mut out); }
        }
        let mut combo = false;
        if self.menu.is_none() {
            let mut used: Vec<u8> = self.pads.values().filter_map(|p| p.index).collect();
            for p in self.pads.values_mut() {
                if p.combo() { combo = true; }
                if !ready { continue; }
                let free = (0..4u8).find(|i| !used.contains(i)).unwrap_or(0);
                let had = p.index.is_some();
                p.update(free, &mut out);
                if !had { if let Some(i) = p.index { log!("{} → joueur {}", p.name, i + 1); used.push(i); } }
            }
        }
        for m in out { self.stream.send(&m); }
        if combo { self.open_menu(); }
    }

    pub fn fatal(&self) -> Option<String> { self.stream.fatal.clone() }

    pub fn draw(&mut self, g: &mut Gfx, t: f32) {
        let frame = self.stream.video.frame.lock().unwrap().take();
        if let Some(f) = frame {
            if self.first_frame.is_none() { self.first_frame = Some(Instant::now()); log!("première image après {:.1} s", self.started.elapsed().as_secs_f32()); }
            if self.tex.as_ref().is_none_or(|x| x.w != f.w || x.h != f.h) { self.tex = g.tex_streaming_yuv(f.w, f.h); }
            if let Some(x) = self.tex.as_mut() {
                let _ = x.raw().update_yuv(None, &f.planes[0], f.pitch[0], &f.planes[1], f.pitch[1], &f.planes[2], f.pitch[2]);
            }
            self.fps.0 += 1;
        }
        if self.fps.1.elapsed() >= Duration::from_secs(1) {
            self.fps.2 = self.fps.0 as f32 / self.fps.1.elapsed().as_secs_f32();
            self.fps = (0, Instant::now(), self.fps.2);
        }
        g.fill(0, 0, ui::W, ui::H, rgba(0, 0, 0, 255));
        if let Some(x) = &self.tex { g.image_fit(x, 0, 0, ui::W, ui::H, 255); }

        if self.first_frame.is_none() || !self.stream.connected && self.started.elapsed() > Duration::from_secs(2) && self.tex.is_none() {
            g.spinner(ui::W / 2, ui::H / 2 - 20, 18, t);
            g.text(&self.game.name, Font::Bold, 20.0, ui::WHITE, ui::W / 2, ui::H / 2 + 14, Align::Center);
            let st = self.stream.status.clone();
            g.text(&st, Font::Regular, 15.0, ui::DIM, ui::W / 2, ui::H / 2 + 42, Align::Center);
        } else if !self.stream.connected {
            g.round(ui::W / 2 - 130, 14, 260, 30, 15, rgba(0, 0, 0, 170));
            let st = self.stream.status.clone();
            g.text(&st, Font::Regular, 14.0, ui::WHITE, ui::W / 2, 19, Align::Center);
        }
        if self.stream.slot_taken {
            g.round(40, ui::H - 70, ui::W - 80, 40, 12, rgba(0, 0, 0, 190));
            g.text("La partie est affichée sur un autre écran : on réessaie…", Font::Regular, 14.0, ui::WHITE, ui::W / 2, ui::H - 60, Align::Center);
        }
        // rappel du menu, quelques secondes après la première image
        if let Some(ff) = self.first_frame {
            let e = ff.elapsed().as_secs_f32();
            if e < 5.0 && self.menu.is_none() {
                let a = if e > 4.0 { ((5.0 - e) * 200.0) as u8 } else { 200 };
                g.round(ui::W / 2 - 150, ui::H - 44, 300, 28, 14, rgba(0, 0, 0, a));
                g.text("SELECT + START (1 s) : menu", Font::Regular, 13.0, rgba(255, 255, 255, a), ui::W / 2, ui::H - 39, Align::Center);
            }
        }
        if self.stats { self.draw_stats(g); }
        if let Some(sel) = self.menu { self.draw_menu(g, sel); }
    }

    fn draw_stats(&mut self, g: &mut Gfx) {
        let v = &self.stream.video;
        let dec = v.decoded.load(Ordering::Relaxed).max(1);
        let ms = v.decode_us.load(Ordering::Relaxed) as f64 / dec as f64 / 1000.0;
        let lines = [
            format!("{:.0} i/s affichées", self.fps.2),
            format!("{} jetées · décodage {:.1} ms", v.dropped.load(Ordering::Relaxed), ms),
            format!("{}", self.tex.as_ref().map(|t| format!("{}×{}", t.w, t.h)).unwrap_or_default()),
        ];
        g.round(8, 8, 200, 62, 8, rgba(0, 0, 0, 150));
        for (i, l) in lines.iter().enumerate() { g.text(l, Font::Regular, 12.0, ui::WHITE, 16, 12 + i as i32 * 18, Align::Left); }
    }

    fn draw_menu(&mut self, g: &mut Gfx, sel: usize) {
        g.fill(0, 0, ui::W, ui::H, rgba(0, 0, 0, 150));
        let items = self.items();
        let (pw, ih) = (380, 42);
        let ph = 70 + items.len() as i32 * ih + 10;
        let (px, py) = ((ui::W - pw) / 2, (ui::H - ph) / 2 - 10);
        g.round(px, py, pw, ph, 18, rgba(30, 32, 44, 235));
        let name = g.ellipsize(&self.game.name, Font::Bold, 19.0, (pw - 40) as f32);
        g.text(&name, Font::Bold, 19.0, ui::WHITE, px + 20, py + 16, Align::Left);
        g.text("Pause", Font::Regular, 13.0, ui::DIM, px + 20, py + 42, Align::Left);
        for (i, it) in items.iter().enumerate() {
            let y = py + 70 + i as i32 * ih;
            let on = i == sel;
            if on { g.round(px + 10, y, pw - 20, ih - 4, 10, ui::WHITE); }
            let c = if on { rgba(20, 20, 28, 255) } else if i == 3 { rgba(255, 150, 150, 255) } else { ui::WHITE };
            g.text(it, Font::Bold, 15.0, c, px + 24, y + 9, Align::Left);
        }
        g.hints(&[("A", "Choisir"), ("B", "Reprendre")]);
    }

    /// Relâche tout avant de partir.
    pub fn close(&mut self) {
        let mut out = Vec::new();
        for p in self.pads.values_mut() { p.release(&mut out); }
        for m in out { self.stream.send(&m); }
    }
}
