//! Dessin : texte (police embarquée, rendue par fontdue), rectangles arrondis, images.
//! Tout est dessiné dans un repère logique de 640×480 (l'écran de la R36S), mis à l'échelle par SDL.
use fontdue::layout::{CoordinateSystem, Layout, LayoutSettings, TextStyle, WrapStyle};
use sdl2::pixels::{Color, PixelFormatEnum};
use sdl2::rect::Rect;
use sdl2::render::{BlendMode, Canvas, Texture, TextureCreator};
use sdl2::video::{Window, WindowContext};
use std::collections::HashMap;
use std::mem::ManuallyDrop;

pub const W: i32 = 640;
pub const H: i32 = 480;

/// Une texture SDL libérée à la destruction (fonctionnalité unsafe_textures : pas de durée de vie).
pub struct Tex { t: ManuallyDrop<Texture>, pub w: u32, pub h: u32 }

impl Tex {
    pub fn raw(&mut self) -> &mut Texture { &mut self.t }
}

impl Drop for Tex {
    fn drop(&mut self) { unsafe { ManuallyDrop::take(&mut self.t).destroy() } }
}

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
pub enum Font { Regular, Bold }

#[derive(Clone, Copy, PartialEq)]
pub enum Align { Left, Center, Right }

#[derive(Hash, PartialEq, Eq)]
struct TextKey { s: String, font: Font, size: u32, wrap: u32, lines: u32 }

pub struct Gfx {
    pub canvas: Canvas<Window>,
    pub tc: TextureCreator<WindowContext>,
    fonts: [fontdue::Font; 2],
    texts: HashMap<TextKey, Tex>,
    corners: HashMap<u32, Tex>,
    layout: Layout,
}

pub const WHITE: Color = Color::RGBA(255, 255, 255, 255);
pub const DIM: Color = Color::RGBA(255, 255, 255, 150);
pub const FAINT: Color = Color::RGBA(255, 255, 255, 90);
pub const ACCENT: Color = Color::RGBA(170, 92, 195, 255); // violet Jellyfin
pub const ACCENT2: Color = Color::RGBA(0, 164, 220, 255); // bleu Jellyfin
pub const BG: Color = Color::RGBA(16, 17, 24, 255);

pub fn rgba(r: u8, g: u8, b: u8, a: u8) -> Color { Color::RGBA(r, g, b, a) }

impl Gfx {
    pub fn new(canvas: Canvas<Window>) -> Gfx {
        let tc = canvas.texture_creator();
        let load = |b: &[u8]| fontdue::Font::from_bytes(b, fontdue::FontSettings::default()).expect("police");
        let fonts = [load(include_bytes!("../assets/NotoSans-Regular.ttf")), load(include_bytes!("../assets/NotoSans-Bold.ttf"))];
        Gfx { canvas, tc, fonts, texts: HashMap::new(), corners: HashMap::new(), layout: Layout::new(CoordinateSystem::PositiveYDown) }
    }

    pub fn tex_rgba(&mut self, w: u32, h: u32, data: &[u8]) -> Option<Tex> {
        let mut t = self.tc.create_texture_static(PixelFormatEnum::ABGR8888, w, h).ok()?;
        t.update(None, data, (w * 4) as usize).ok()?;
        t.set_blend_mode(BlendMode::Blend);
        Some(Tex { t: ManuallyDrop::new(t), w, h })
    }

    pub fn tex_streaming_yuv(&mut self, w: u32, h: u32) -> Option<Tex> {
        let t = self.tc.create_texture_streaming(PixelFormatEnum::IYUV, w, h).ok()?;
        Some(Tex { t: ManuallyDrop::new(t), w, h })
    }

    // ------------------------------------------------------------------ texte

    fn font(&self, f: Font) -> &fontdue::Font { &self.fonts[f as usize] }

    /// Largeur approximative (sans crénage), pour couper une ligne.
    pub fn measure(&self, s: &str, font: Font, size: f32) -> f32 {
        let f = self.font(font);
        s.chars().map(|c| f.metrics(c, size).advance_width).sum()
    }

    /// Coupe une ligne trop longue avec « … ».
    pub fn ellipsize(&self, s: &str, font: Font, size: f32, max_w: f32) -> String {
        if self.measure(s, font, size) <= max_w { return s.to_string(); }
        let ell = self.measure("…", font, size);
        let f = self.font(font);
        let mut w = 0.0;
        let mut out = String::new();
        for c in s.chars() {
            let a = f.metrics(c, size).advance_width;
            if w + a + ell > max_w { break; }
            w += a;
            out.push(c);
        }
        out.trim_end().to_string() + "…"
    }

    fn render_text(&mut self, s: &str, font: Font, size: f32, wrap: u32, max_lines: u32) -> Option<Tex> {
        let settings = LayoutSettings {
            max_width: if wrap > 0 { Some(wrap as f32) } else { None },
            wrap_style: WrapStyle::Word,
            ..LayoutSettings::default()
        };
        self.layout.reset(&settings);
        let fonts = &self.fonts;
        self.layout.append(fonts, &TextStyle::new(s, size, font as usize));
        let line_h = fonts[font as usize].horizontal_line_metrics(size).map(|m| m.new_line_size).unwrap_or(size * 1.3);
        // garde les `max_lines` premières lignes entières
        let all = self.layout.glyphs();
        let (end, bottom) = match self.layout.lines() {
            Some(lp) if !lp.is_empty() => {
                let n = if max_lines > 0 { (max_lines as usize).min(lp.len()) } else { lp.len() };
                let last = &lp[n - 1];
                (last.glyph_end + 1, last.baseline_y - last.min_descent)
            }
            _ => (all.len(), line_h),
        };
        let glyphs: Vec<_> = all[..end.min(all.len())].to_vec();
        let w = glyphs.iter().map(|g| g.x + g.width as f32).fold(1.0f32, f32::max).ceil() as u32 + 1;
        let h = bottom.ceil().max(1.0) as u32 + 2;
        let mut buf = vec![0u8; (w * h * 4) as usize];
        for g in &glyphs {
            if g.width == 0 { continue; }
            let (m, cov) = fonts[g.font_index].rasterize_config(g.key);
            for yy in 0..m.height {
                for xx in 0..m.width {
                    let px = g.x as i32 + xx as i32;
                    let py = g.y as i32 + yy as i32;
                    if px < 0 || py < 0 || px >= w as i32 || py >= h as i32 { continue; }
                    let a = cov[yy * m.width + xx];
                    let i = ((py as u32 * w + px as u32) * 4) as usize;
                    buf[i] = 255; buf[i + 1] = 255; buf[i + 2] = 255;
                    buf[i + 3] = buf[i + 3].max(a);
                }
            }
        }
        self.tex_rgba(w, h, &buf)
    }

    fn text_key(&mut self, s: &str, font: Font, size: f32, wrap: u32, lines: u32) -> Option<TextKey> {
        if s.is_empty() { return None; }
        let key = TextKey { s: s.to_string(), font, size: (size * 10.0) as u32, wrap, lines };
        if !self.texts.contains_key(&key) {
            if self.texts.len() > 400 { self.texts.clear(); }
            let t = self.render_text(s, font, size, wrap, lines)?;
            self.texts.insert(TextKey { s: s.to_string(), font, size: key.size, wrap, lines }, t);
        }
        Some(key)
    }

    /// Une ligne de texte ; renvoie sa largeur. `y` = haut de la ligne.
    pub fn text(&mut self, s: &str, font: Font, size: f32, color: Color, x: i32, y: i32, align: Align) -> i32 {
        self.text_wrap(s, font, size, color, x, y, 0, 1, align).0
    }

    /// Texte sur plusieurs lignes (coupé aux mots, au plus `lines` lignes) ; renvoie (largeur, hauteur).
    #[allow(clippy::too_many_arguments)]
    pub fn text_wrap(&mut self, s: &str, font: Font, size: f32, color: Color, x: i32, y: i32, wrap: u32, lines: u32, align: Align) -> (i32, i32) {
        let Some(key) = self.text_key(s, font, size, wrap, lines) else { return (0, 0) };
        let Some(t) = self.texts.get_mut(&key) else { return (0, 0) };
        let (w, h) = (t.w as i32, t.h as i32);
        let x = match align { Align::Left => x, Align::Center => x - w / 2, Align::Right => x - w };
        t.t.set_color_mod(color.r, color.g, color.b);
        t.t.set_alpha_mod(color.a);
        let _ = self.canvas.copy(&t.t, None, Rect::new(x, y, w as u32, h as u32));
        (w, h)
    }

    pub fn line_height(&self, font: Font, size: f32) -> i32 {
        self.font(font).horizontal_line_metrics(size).map(|m| m.new_line_size.ceil() as i32).unwrap_or((size * 1.3) as i32)
    }

    // ------------------------------------------------------------------ formes

    pub fn fill(&mut self, x: i32, y: i32, w: i32, h: i32, c: Color) {
        if w <= 0 || h <= 0 { return; }
        self.canvas.set_blend_mode(BlendMode::Blend);
        self.canvas.set_draw_color(c);
        let _ = self.canvas.fill_rect(Rect::new(x, y, w as u32, h as u32));
    }

    fn corner(&mut self, r: u32) -> &mut Tex {
        if !self.corners.contains_key(&r) {
            let mut buf = vec![0u8; (r * r * 4) as usize];
            for y in 0..r {
                for x in 0..r {
                    let dx = r as f32 - (x as f32 + 0.5);
                    let dy = r as f32 - (y as f32 + 0.5);
                    let a = (r as f32 - (dx * dx + dy * dy).sqrt() + 0.5).clamp(0.0, 1.0);
                    let i = ((y * r + x) * 4) as usize;
                    buf[i] = 255; buf[i + 1] = 255; buf[i + 2] = 255; buf[i + 3] = (a * 255.0) as u8;
                }
            }
            let t = self.tex_rgba(r, r, &buf).expect("coin");
            self.corners.insert(r, t);
        }
        self.corners.get_mut(&r).unwrap()
    }

    /// Rectangle aux coins arrondis, plein.
    pub fn round(&mut self, x: i32, y: i32, w: i32, h: i32, r: i32, c: Color) {
        let r = r.min(w / 2).min(h / 2).max(0);
        if r == 0 { self.fill(x, y, w, h, c); return; }
        self.fill(x, y + r, w, h - 2 * r, c);
        self.fill(x + r, y, w - 2 * r, r, c);
        self.fill(x + r, y + h - r, w - 2 * r, r, c);
        let ru = r as u32;
        let t: *mut Tex = self.corner(ru);
        unsafe {
            let t = &mut *t;
            t.t.set_color_mod(c.r, c.g, c.b);
            t.t.set_alpha_mod(c.a);
            let cv = &mut self.canvas;
            let _ = cv.copy_ex(&t.t, None, Rect::new(x, y, ru, ru), 0.0, None, false, false);
            let _ = cv.copy_ex(&t.t, None, Rect::new(x + w - r, y, ru, ru), 0.0, None, true, false);
            let _ = cv.copy_ex(&t.t, None, Rect::new(x, y + h - r, ru, ru), 0.0, None, false, true);
            let _ = cv.copy_ex(&t.t, None, Rect::new(x + w - r, y + h - r, ru, ru), 0.0, None, true, true);
        }
    }

    /// Contour arrondi (épaisseur `t`), dessiné comme deux rectangles arrondis n'est pas possible
    /// sans masque : on trace un anneau avec quatre bandes + coins.
    pub fn ring(&mut self, x: i32, y: i32, w: i32, h: i32, r: i32, t: i32, c: Color) {
        // bandes droites
        self.fill(x + r, y, w - 2 * r, t, c);
        self.fill(x + r, y + h - t, w - 2 * r, t, c);
        self.fill(x, y + r, t, h - 2 * r, c);
        self.fill(x + w - t, y + r, t, h - 2 * r, c);
        // coins : quart d'anneau rendu à la volée (mis en cache par rayon et épaisseur)
        let key = 10_000 + (r as u32) * 16 + t as u32;
        if !self.corners.contains_key(&key) {
            let ru = r as u32;
            let mut buf = vec![0u8; (ru * ru * 4) as usize];
            for yy in 0..ru {
                for xx in 0..ru {
                    let dx = r as f32 - (xx as f32 + 0.5);
                    let dy = r as f32 - (yy as f32 + 0.5);
                    let d = (dx * dx + dy * dy).sqrt();
                    let outer = (r as f32 - d + 0.5).clamp(0.0, 1.0);
                    let inner = (d - (r - t) as f32 + 0.5).clamp(0.0, 1.0);
                    let i = ((yy * ru + xx) * 4) as usize;
                    buf[i] = 255; buf[i + 1] = 255; buf[i + 2] = 255; buf[i + 3] = (outer * inner * 255.0) as u8;
                }
            }
            if let Some(tx) = self.tex_rgba(ru, ru, &buf) { self.corners.insert(key, tx); }
        }
        if let Some(tx) = self.corners.get_mut(&key) {
            tx.t.set_color_mod(c.r, c.g, c.b);
            tx.t.set_alpha_mod(c.a);
            let ru = r as u32;
            let cv = &mut self.canvas;
            let _ = cv.copy_ex(&tx.t, None, Rect::new(x, y, ru, ru), 0.0, None, false, false);
            let _ = cv.copy_ex(&tx.t, None, Rect::new(x + w - r, y, ru, ru), 0.0, None, true, false);
            let _ = cv.copy_ex(&tx.t, None, Rect::new(x, y + h - r, ru, ru), 0.0, None, false, true);
            let _ = cv.copy_ex(&tx.t, None, Rect::new(x + w - r, y + h - r, ru, ru), 0.0, None, true, true);
        }
    }

    pub fn image(&mut self, t: &Tex, x: i32, y: i32, w: i32, h: i32, alpha: u8) {
        if w <= 0 || h <= 0 { return; }
        let raw = t as *const Tex as *mut Tex;
        unsafe {
            (*raw).t.set_alpha_mod(alpha);
            (*raw).t.set_color_mod(255, 255, 255);
            let _ = self.canvas.copy(&(*raw).t, None, Rect::new(x, y, w as u32, h as u32));
        }
    }

    /// Image entière dans le cadre, proportions gardées, centrée.
    pub fn image_fit(&mut self, t: &Tex, x: i32, y: i32, w: i32, h: i32, alpha: u8) -> (i32, i32, i32, i32) {
        let s = (w as f32 / t.w as f32).min(h as f32 / t.h as f32);
        let (dw, dh) = ((t.w as f32 * s) as i32, (t.h as f32 * s) as i32);
        let r = (x + (w - dw) / 2, y + (h - dh) / 2, dw, dh);
        self.image(t, r.0, r.1, r.2, r.3, alpha);
        r
    }

    /// Pastille de bouton (« A », « B »…) suivie de son action ; renvoie la largeur occupée.
    pub fn hint(&mut self, key: &str, label: &str, x: i32, y: i32) -> i32 {
        let kw = (self.measure(key, Font::Bold, 12.0) as i32 + 12).max(20);
        self.round(x, y, kw, 20, 10, rgba(255, 255, 255, 230));
        self.text(key, Font::Bold, 12.0, rgba(20, 20, 28, 255), x + kw / 2, y + 2, Align::Center);
        let lw = self.text(label, Font::Regular, 13.0, DIM, x + kw + 6, y + 1, Align::Left);
        kw + 6 + lw + 16
    }

    /// Barre d'aide en bas de l'écran : [(touche, action)].
    pub fn hints(&mut self, items: &[(&str, &str)]) {
        self.fill(0, H - 34, W, 34, rgba(0, 0, 0, 120));
        let mut x = 14;
        for (k, l) in items { x += self.hint(k, l, x, H - 27); }
    }

    /// Petit indicateur d'attente qui tourne.
    pub fn spinner(&mut self, cx: i32, cy: i32, r: i32, t: f32) {
        for i in 0..8 {
            let a = i as f32 / 8.0 * std::f32::consts::TAU + t * 6.0;
            let alpha = (40 + (i * 27)) as u8;
            let (x, y) = (cx + (a.cos() * r as f32) as i32, cy + (a.sin() * r as f32) as i32);
            self.round(x - 3, y - 3, 6, 6, 3, rgba(255, 255, 255, alpha));
        }
    }
}
