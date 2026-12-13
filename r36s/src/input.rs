//! Navigation dans l'interface : manette (SDL GameController), joystick brut, clavier du PC.
//! Les directions tenues se répètent ; A/B suivent la disposition choisie (A à droite sur la R36S).
use sdl2::controller::{Axis, Button};
use sdl2::event::Event;
use sdl2::keyboard::Keycode;
use std::time::{Duration, Instant};

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Nav { Up, Down, Left, Right, Accept, Back, X, Y, L, R, Start, Select, Home }

impl Nav {
    fn is_dir(self) -> bool { matches!(self, Nav::Up | Nav::Down | Nav::Left | Nav::Right) }
}

pub struct Input {
    pub swap_ab: bool,
    held: Vec<(Nav, Instant, Instant)>,
    stick: (i16, i16),
    /// Texte tapé au clavier du PC (pour le clavier à l'écran).
    pub typed: Vec<String>,
    /// Clavier à l'écran ouvert : Entrée = valider, Échap = annuler.
    pub text_mode: bool,
}

const FIRST: Duration = Duration::from_millis(380);
const EVERY: Duration = Duration::from_millis(85);

impl Input {
    pub fn new(swap_ab: bool) -> Input { Input { swap_ab, held: Vec::new(), stick: (0, 0), typed: Vec::new(), text_mode: false } }

    fn press(&mut self, n: Nav, out: &mut Vec<Nav>) {
        out.push(n);
        if n.is_dir() && !self.held.iter().any(|h| h.0 == n) { self.held.push((n, Instant::now() + FIRST, Instant::now())); }
    }

    fn release(&mut self, n: Nav) { self.held.retain(|h| h.0 != n); }

    fn button(&self, b: Button) -> Option<Nav> {
        Some(match b {
            Button::A => if self.swap_ab { Nav::Back } else { Nav::Accept },
            Button::B => if self.swap_ab { Nav::Accept } else { Nav::Back },
            Button::X => if self.swap_ab { Nav::Y } else { Nav::X },
            Button::Y => if self.swap_ab { Nav::X } else { Nav::Y },
            Button::DPadUp => Nav::Up, Button::DPadDown => Nav::Down,
            Button::DPadLeft => Nav::Left, Button::DPadRight => Nav::Right,
            Button::LeftShoulder => Nav::L, Button::RightShoulder => Nav::R,
            Button::Start => Nav::Start, Button::Back => Nav::Select, Button::Guide => Nav::Home,
            _ => return None,
        })
    }

    /// Clavier du PC (et touches que certains firmwares envoient comme clavier).
    fn key(k: Keycode) -> Option<Nav> {
        Some(match k {
            Keycode::Up => Nav::Up, Keycode::Down => Nav::Down, Keycode::Left => Nav::Left, Keycode::Right => Nav::Right,
            Keycode::Return | Keycode::KpEnter => Nav::Accept,
            Keycode::Escape => Nav::Back,
            Keycode::PageUp => Nav::L, Keycode::PageDown => Nav::R,
            Keycode::F1 => Nav::Start, Keycode::F2 => Nav::Select, Keycode::F3 => Nav::X, Keycode::F4 => Nav::Y,
            Keycode::Home => Nav::Home,
            _ => return None,
        })
    }

    pub fn event(&mut self, ev: &Event, out: &mut Vec<Nav>) {
        match ev {
            Event::ControllerButtonDown { button, .. } => { if let Some(n) = self.button(*button) { self.press(n, out); } }
            Event::ControllerButtonUp { button, .. } => { if let Some(n) = self.button(*button) { self.release(n); } }
            Event::ControllerAxisMotion { axis, value, .. } => {
                let v = *value;
                match axis {
                    Axis::LeftX => { self.stick_dir(self.stick.0, v, Nav::Left, Nav::Right, out); self.stick.0 = v; }
                    Axis::LeftY => { self.stick_dir(self.stick.1, v, Nav::Up, Nav::Down, out); self.stick.1 = v; }
                    Axis::TriggerLeft if v > 20000 => out.push(Nav::L),
                    Axis::TriggerRight if v > 20000 => out.push(Nav::R),
                    _ => {}
                }
            }
            Event::KeyDown { keycode: Some(k), repeat: false, .. } => {
                if *k == Keycode::Backspace || (self.text_mode && *k == Keycode::Delete) { out.push(Nav::Back); }
                if self.text_mode {
                    match *k {
                        Keycode::Return | Keycode::KpEnter => { out.push(Nav::Start); return; }
                        Keycode::Escape => { out.push(Nav::Select); return; }
                        _ => {}
                    }
                }
                if let Some(n) = Self::key(*k) { self.press(n, out); }
            }
            Event::KeyUp { keycode: Some(k), .. } => { if let Some(n) = Self::key(*k) { self.release(n); } }
            // Wayland envoie aussi Retour arrière / Suppr comme caractères de contrôle : on les ignore
            Event::TextInput { text, .. } => {
                let t: String = text.chars().filter(|c| !c.is_control()).collect();
                if !t.is_empty() { self.typed.push(t); }
            }
            _ => {}
        }
    }

    fn stick_dir(&mut self, old: i16, v: i16, neg: Nav, pos: Nav, out: &mut Vec<Nav>) {
        const T: i16 = 16000;
        let state = |x: i16| if x < -T { -1 } else if x > T { 1 } else { 0 };
        let (a, b) = (state(old), state(v));
        if a == b { return; }
        self.release(neg); self.release(pos);
        if b < 0 { self.press(neg, out); } else if b > 0 { self.press(pos, out); }
    }

    /// Répétition des directions tenues.
    pub fn repeat(&mut self, out: &mut Vec<Nav>) {
        let now = Instant::now();
        for h in self.held.iter_mut() {
            if now >= h.1 { out.push(h.0); h.1 = now + EVERY; }
        }
    }

    pub fn clear(&mut self) { self.held.clear(); self.typed.clear(); }
}
