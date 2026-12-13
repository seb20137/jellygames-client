//! Clavier à l'écran (adresse du serveur, nom, mot de passe).
//! A = touche, B = effacer, Y = espace, L = majuscules, Start = valider, Select = annuler.
//! Au PC, le clavier physique tape directement.
use crate::input::Nav;
use crate::ui::{self, Align, Font, Gfx, rgba};

const ROWS: [&str; 4] = ["1234567890-", "azertyuiop/", "qsdfghjklm:", "wxcvbn._@?!"];
const SPECIAL: [&str; 5] = ["Maj", "espace", "Suppr", "http://", "OK"];

pub struct Osk {
    pub title: String,
    pub text: String,
    pub secret: bool,
    row: usize,
    col: usize,
    shift: bool,
}

pub enum OskResult { None, Done(String), Cancel }

impl Osk {
    pub fn new(title: &str, text: &str, secret: bool) -> Osk {
        Osk { title: title.into(), text: text.into(), secret, row: 1, col: 0, shift: false }
    }

    fn row_len(r: usize) -> usize { if r < 4 { ROWS[r].chars().count() } else { SPECIAL.len() } }

    fn key_at(&self, r: usize, c: usize) -> String {
        if r < 4 {
            let ch = ROWS[r].chars().nth(c).unwrap_or(' ');
            if self.shift { ch.to_uppercase().collect() } else { ch.to_string() }
        } else { SPECIAL[c].to_string() }
    }

    pub fn typed(&mut self, s: &str) { self.text.push_str(s); }

    pub fn nav(&mut self, n: Nav) -> OskResult {
        match n {
            Nav::Up => { self.row = (self.row + 4) % 5; self.col = self.col.min(Self::row_len(self.row) - 1); }
            Nav::Down => { self.row = (self.row + 1) % 5; self.col = self.col.min(Self::row_len(self.row) - 1); }
            Nav::Left => { let l = Self::row_len(self.row); self.col = (self.col + l - 1) % l; }
            Nav::Right => { self.col = (self.col + 1) % Self::row_len(self.row); }
            Nav::Back => { self.text.pop(); }
            Nav::Y => self.text.push(' '),
            Nav::L | Nav::R => self.shift = !self.shift,
            Nav::Start => return OskResult::Done(self.text.clone()),
            Nav::Select | Nav::Home => return OskResult::Cancel,
            Nav::Accept => {
                if self.row < 4 { self.text += &self.key_at(self.row, self.col); if self.shift { self.shift = false; } }
                else {
                    match self.col {
                        0 => self.shift = !self.shift,
                        1 => self.text.push(' '),
                        2 => { self.text.pop(); }
                        3 => self.text += "http://",
                        _ => return OskResult::Done(self.text.clone()),
                    }
                }
            }
            Nav::X => self.text += ".",
        }
        OskResult::None
    }

    pub fn draw(&self, g: &mut Gfx) {
        g.fill(0, 0, ui::W, ui::H, rgba(0, 0, 0, 170));
        let (px, py, pw, ph) = (20, 70, 600, 360);
        g.round(px, py, pw, ph, 18, rgba(34, 36, 48, 245));
        g.text(&self.title, Font::Bold, 18.0, ui::WHITE, px + 20, py + 14, Align::Left);
        // champ
        g.round(px + 20, py + 46, pw - 40, 40, 10, rgba(0, 0, 0, 120));
        let shown = if self.secret { "•".repeat(self.text.chars().count()) } else { self.text.clone() };
        let shown = format!("{shown}|");
        let maxw = (pw - 64) as f32;
        let mut s = shown.clone();
        while g.measure(&s, Font::Regular, 18.0) > maxw && s.chars().count() > 1 { s = s.chars().skip(1).collect(); }
        g.text(&s, Font::Regular, 18.0, ui::WHITE, px + 32, py + 54, Align::Left);
        // touches
        let ky = py + 100;
        let (kw, kh, gap) = (48, 40, 5);
        for r in 0..4 {
            let n = Self::row_len(r) as i32;
            let x0 = px + (pw - (n * kw + (n - 1) * gap)) / 2;
            for c in 0..n as usize {
                let x = x0 + c as i32 * (kw + gap);
                let y = ky + r as i32 * (kh + gap);
                let sel = self.row == r && self.col == c;
                g.round(x, y, kw, kh, 8, if sel { ui::WHITE } else { rgba(255, 255, 255, 28) });
                g.text(&self.key_at(r, c), Font::Bold, 18.0, if sel { rgba(20, 20, 28, 255) } else { ui::WHITE }, x + kw / 2, y + 8, Align::Center);
            }
        }
        let widths = [70, 160, 70, 110, 90];
        let total: i32 = widths.iter().sum::<i32>() + gap * 4;
        let mut x = px + (pw - total) / 2;
        let y = ky + 4 * (kh + gap);
        for (c, w) in widths.iter().enumerate() {
            let sel = self.row == 4 && self.col == c;
            let on = c == 0 && self.shift;
            let bg = if sel { ui::WHITE } else if c == 4 { ui::ACCENT } else if on { rgba(255, 255, 255, 90) } else { rgba(255, 255, 255, 28) };
            g.round(x, y, *w, kh, 8, bg);
            g.text(SPECIAL[c], Font::Bold, 15.0, if sel { rgba(20, 20, 28, 255) } else { ui::WHITE }, x + w / 2, y + 10, Align::Center);
            x += w + gap;
        }
        g.fill(0, ui::H - 34, ui::W, 34, ui::BG);
        g.hints(&[("A", "Touche"), ("B", "Effacer"), ("Y", "Espace"), ("L", "Maj."), ("START", "Valider"), ("SELECT", "Annuler")]);
    }
}
