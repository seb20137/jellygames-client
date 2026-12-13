//! Manette (SDL GameController) et clavier → messages Selkies `js,…` dans l'ordre « standard »
//! de l'API Gamepad du W3C (17 boutons, 4 axes), comme GamepadBridge.kt.
//!
//! - branchée au serveur au premier appui ;
//! - seuls les changements partent ;
//! - Select + Start maintenus 1 s (ou Échap au clavier) : menu de l'app, jamais envoyé au jeu.
use base64::Engine;
use sdl2::controller::{Axis, Button};
use sdl2::keyboard::Keycode;
use std::time::{Duration, Instant};

pub const BUTTONS: usize = 17;
pub const AXES: usize = 4;

pub struct Pad {
    pub name: String,
    pub index: Option<u8>,
    b: [f32; BUTTONS],
    a: [f32; AXES],
    sent_b: [f32; BUTTONS],
    sent_a: [f32; AXES],
    combo_since: Option<Instant>,
    combo_fired: bool,
}

pub fn button_index(b: Button) -> Option<usize> {
    Some(match b {
        Button::A => 0, Button::B => 1, Button::X => 2, Button::Y => 3,
        Button::LeftShoulder => 4, Button::RightShoulder => 5,
        Button::Back => 8, Button::Start => 9,
        Button::LeftStick => 10, Button::RightStick => 11,
        Button::DPadUp => 12, Button::DPadDown => 13, Button::DPadLeft => 14, Button::DPadRight => 15,
        Button::Guide => 16,
        _ => return None,
    })
}

/// Clavier du PC : Entrée = A, Retour arrière = B, flèches = croix, ZQSD/WASD = stick gauche…
pub fn key_index(k: Keycode) -> Option<usize> {
    Some(match k {
        Keycode::Return | Keycode::Space => 0,
        Keycode::Backspace => 1,
        Keycode::X => 2, Keycode::C => 3,
        Keycode::Q => 4, Keycode::E => 5,
        Keycode::Num1 => 6, Keycode::Num3 => 7,
        Keycode::Tab => 8, Keycode::P => 9,
        Keycode::Up => 12, Keycode::Down => 13, Keycode::Left => 14, Keycode::Right => 15,
        _ => return None,
    })
}

impl Pad {
    pub fn new(name: &str) -> Pad {
        Pad { name: name.into(), index: None, b: [0.0; BUTTONS], a: [0.0; AXES], sent_b: [0.0; BUTTONS], sent_a: [0.0; AXES],
            combo_since: None, combo_fired: false }
    }

    pub fn set_button(&mut self, i: usize, down: bool) { self.b[i] = if down { 1.0 } else { 0.0 }; }

    pub fn set_axis(&mut self, axis: Axis, v: i16) {
        let f = (v as f32 / 32767.0).clamp(-1.0, 1.0);
        match axis {
            Axis::LeftX => self.a[0] = dead(f), Axis::LeftY => self.a[1] = dead(f),
            Axis::RightX => self.a[2] = dead(f), Axis::RightY => self.a[3] = dead(f),
            Axis::TriggerLeft => self.b[6] = f.max(0.0), Axis::TriggerRight => self.b[7] = f.max(0.0),
        }
    }

    pub fn set_stick_key(&mut self, axis: usize, v: f32) { self.a[axis] = v; }

    /// Select + Start tenus 1 s : vrai une fois.
    pub fn combo(&mut self) -> bool {
        if self.b[8] > 0.5 && self.b[9] > 0.5 {
            let t = *self.combo_since.get_or_insert_with(Instant::now);
            if !self.combo_fired && t.elapsed() >= Duration::from_secs(1) { self.combo_fired = true; return true; }
        } else { self.combo_since = None; self.combo_fired = false; }
        false
    }

    fn connect_msg(&self, idx: u8) -> String {
        format!("js,c,{idx},{},{AXES},{BUTTONS}", base64::engine::general_purpose::STANDARD.encode(&self.name))
    }

    /// Messages à envoyer pour l'état courant. `free` = premier n° de joueur libre.
    pub fn update(&mut self, free: u8, out: &mut Vec<String>) {
        if self.combo_since.is_some() { return; } // pendant le combo, rien ne part au jeu
        let mut b = self.b;
        for (i, x) in b.iter_mut().enumerate() { if i != 6 && i != 7 { *x = if *x > 0.5 { 1.0 } else { 0.0 }; } }
        let idx = match self.index {
            Some(i) => i,
            None => {
                if b.iter().all(|x| *x == 0.0) && self.a.iter().all(|x| x.abs() <= 0.5) { return; }
                self.index = Some(free);
                out.push(self.connect_msg(free));
                free
            }
        };
        for i in 0..BUTTONS {
            if i == 16 || b[i] == self.sent_b[i] { continue; }
            self.sent_b[i] = b[i];
            out.push(format!("js,b,{idx},{i},{}", wire(b[i])));
        }
        for i in 0..AXES {
            let v = self.a[i];
            if (v - self.sent_a[i]).abs() > 0.004 || (v == 0.0 && self.sent_a[i] != 0.0) {
                self.sent_a[i] = v;
                out.push(format!("js,a,{idx},{i},{}", wire(v)));
            }
        }
    }

    /// Tout relâcher (ouverture du menu).
    pub fn release(&mut self, out: &mut Vec<String>) {
        if let Some(idx) = self.index {
            for i in 0..BUTTONS { if self.sent_b[i] != 0.0 { out.push(format!("js,b,{idx},{i},0")); } }
            for i in 0..AXES { if self.sent_a[i] != 0.0 { out.push(format!("js,a,{idx},{i},0")); } }
        }
        self.b = [0.0; BUTTONS]; self.a = [0.0; AXES]; self.sent_b = [0.0; BUTTONS]; self.sent_a = [0.0; AXES];
    }

    /// Après une reconnexion du stream : js,d puis js,c.
    pub fn reconnect(&mut self, out: &mut Vec<String>) {
        if let Some(idx) = self.index {
            out.push(format!("js,d,{idx}"));
            out.push(self.connect_msg(idx));
            self.sent_b = [0.0; BUTTONS]; self.sent_a = [0.0; AXES];
        }
    }
}

fn dead(f: f32) -> f32 { if f.abs() < 0.08 { 0.0 } else { f } }

fn wire(v: f32) -> String {
    if v == 0.0 { "0".into() } else if v == 1.0 { "1".into() } else { format!("{v:.4}") }
}
