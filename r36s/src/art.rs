//! Images des jeux (affiches, fonds, logos) : téléchargées et réduites par un fil de fond,
//! gardées sur disque déjà réduites (la R36S ne redécode jamais une image de 4K deux fois).
use crate::api::{Api, Game};
use crate::ui::{Gfx, Tex};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::mpsc::{Receiver, Sender, channel};
use std::sync::{Arc, Condvar, Mutex};

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub enum Kind {
    /// Affiche 2:3, recadrée à la taille donnée.
    Poster(u16, u16),
    /// Fond flou pour l'écran (4:3, petit, flouté : agrandi par SDL), tiré de l'affiche : les
    /// fonds du serveur font jusqu'à 3840×1240, trop lourds à décoder pour un flou de 96×72.
    Backdrop,
    /// Logo du jeu, transparence gardée, tient dans la taille donnée.
    Logo(u16, u16),
}

struct Job { key: String, url: String, kind: Kind }

struct Queue { jobs: Mutex<Vec<Job>>, cv: Condvar }

pub struct Art {
    queue: Arc<Queue>,
    rx: Receiver<(String, Option<(u32, u32, Vec<u8>)>)>,
    tex: HashMap<String, Option<Tex>>,
    /// Images reçues depuis le dernier retour de mémoire au système.
    since_trim: u32,
}

unsafe extern "C" { fn malloc_trim(pad: usize) -> i32; }

fn cache_dir() -> PathBuf { crate::config::dir().join("cache") }

impl Art {
    pub fn new(api: Api) -> Art {
        let queue = Arc::new(Queue { jobs: Mutex::new(Vec::new()), cv: Condvar::new() });
        let (tx, rx) = channel();
        let _ = std::fs::create_dir_all(cache_dir());
        for i in 0..2 {
            let (q, tx, api) = (queue.clone(), tx.clone(), api.clone());
            std::thread::Builder::new().name(format!("images-{i}")).spawn(move || worker(q, tx, api)).unwrap();
        }
        Art { queue, rx, tex: HashMap::new(), since_trim: 0 }
    }

    /// Clé + adresse de l'image d'un jeu, ou None s'il n'en a pas.
    fn source(g: &Game, kind: Kind) -> Option<(String, String)> {
        let (name, alt) = match kind { Kind::Poster(..) => ("poster", Some("cover")), Kind::Backdrop => ("poster", Some("cover")), Kind::Logo(..) => ("logo", None) };
        let pick = |n: &str| g.art.get(n).map(|v| (n.to_string(), format!("/Games/Art/{}/{n}?v={v}", g.id)));
        let (n, url) = pick(name).or_else(|| alt.and_then(pick)).or_else(|| {
            (matches!(kind, Kind::Poster(..)) && g.has_cover).then(|| ("cover".to_string(), format!("/Games/Cover/{}", g.id)))
        })?;
        let v = g.art.get(&n).copied().unwrap_or(0);
        let k = match kind { Kind::Poster(w, h) => format!("p{w}x{h}"), Kind::Backdrop => "bg".into(), Kind::Logo(w, h) => format!("l{w}x{h}") };
        Some((format!("{}-{n}-{v}-{k}", g.id), url))
    }

    /// L'image si elle est prête ; sinon la demande (les dernières demandées passent en premier).
    pub fn get(&mut self, g: &Game, kind: Kind) -> Option<&Tex> {
        let (key, url) = Self::source(g, kind)?;
        if !self.tex.contains_key(&key) {
            self.tex.insert(key.clone(), None);
            let mut q = self.queue.jobs.lock().unwrap();
            q.push(Job { key: key.clone(), url, kind });
            self.queue.cv.notify_one();
        }
        self.tex.get(&key).and_then(|t| t.as_ref())
    }

    /// Le jeu a-t-il une image de ce genre ?
    pub fn has(g: &Game, kind: Kind) -> bool { Self::source(g, kind).is_some() }

    /// Images prêtes → textures (fil principal).
    pub fn poll(&mut self, g: &mut Gfx) {
        while let Ok((key, img)) = self.rx.try_recv() {
            let t = img.and_then(|(w, h, data)| g.tex_rgba(w, h, &data));
            self.tex.insert(key, t);
            self.since_trim += 1;
        }
        // décodages finis : la mémoire de travail des images retourne au système (1 Go sur la console)
        if self.since_trim > 0 && self.queue.jobs.lock().map(|q| q.is_empty()).unwrap_or(false) {
            self.since_trim = 0;
            unsafe { malloc_trim(0); }
        }
        // garde la mémoire raisonnable (1 Go sur la console)
        if self.tex.len() > 160 {
            self.tex.retain(|_, v| v.is_none()); // relues depuis le disque au besoin
        }
    }
}

fn worker(q: Arc<Queue>, tx: Sender<(String, Option<(u32, u32, Vec<u8>)>)>, api: Api) {
    loop {
        let job = {
            let mut jobs = q.jobs.lock().unwrap();
            while jobs.is_empty() { jobs = q.cv.wait(jobs).unwrap(); }
            jobs.pop().unwrap()
        };
        let r = load(&api, &job);
        if r.is_none() { crate::log!("image {} indisponible", job.key); }
        if tx.send((job.key, r)).is_err() { return; }
    }
}

fn load(api: &Api, job: &Job) -> Option<(u32, u32, Vec<u8>)> {
    let path = cache_dir().join(format!("{}.rgba", job.key.replace(['/', '\\', ':'], "_")));
    if let Ok(b) = std::fs::read(&path) {
        if b.len() > 8 {
            let w = u32::from_le_bytes(b[0..4].try_into().ok()?);
            let h = u32::from_le_bytes(b[4..8].try_into().ok()?);
            if b.len() == 8 + (w * h * 4) as usize { return Some((w, h, b[8..].to_vec())); }
        }
    }
    let bytes = api.bytes(&job.url).ok()?;
    let img = image::load_from_memory(&bytes).ok()?;
    drop(bytes);
    // une affiche décodée donne aussi le fond flou du jeu (même source) : un seul téléchargement
    if let Kind::Poster(..) = job.kind {
        if let Some(base) = job.key.rsplit_once('-').map(|(b, _)| b) {
            let bg = cache_dir().join(format!("{}-bg.rgba", base.replace(['/', '\\', ':'], "_")));
            if !bg.exists() { save(&bg, 96, 72, &backdrop(&img)); }
        }
    }
    let out = match job.kind {
        Kind::Poster(w, h) => fill(&img, w as u32, h as u32),
        Kind::Backdrop => backdrop(&img),
        Kind::Logo(w, h) => image::imageops::thumbnail(&img.to_rgba8(), {
            let s = (w as f32 / img.width() as f32).min(h as f32 / img.height() as f32).min(1.0);
            ((img.width() as f32 * s) as u32).max(1)
        }, {
            let s = (w as f32 / img.width() as f32).min(h as f32 / img.height() as f32).min(1.0);
            ((img.height() as f32 * s) as u32).max(1)
        }),
    };
    let (w, h) = out.dimensions();
    let data = out.into_raw();
    save(&path, w, h, &data);
    Some((w, h, data))
}

fn save(path: &std::path::Path, w: u32, h: u32, data: &[u8]) {
    let mut file = Vec::with_capacity(8 + data.len());
    file.extend_from_slice(&w.to_le_bytes());
    file.extend_from_slice(&h.to_le_bytes());
    file.extend_from_slice(data);
    let _ = std::fs::write(path, file);
}

fn backdrop(img: &image::DynamicImage) -> image::RgbaImage {
    let mut b = fill(img, 96, 72);
    blur(&mut b, 96, 72, 3);
    blur(&mut b, 96, 72, 3);
    b
}

/// Remplit w×h en recadrant au centre.
fn fill(img: &image::DynamicImage, w: u32, h: u32) -> image::RgbaImage {
    let (iw, ih) = (img.width(), img.height());
    let s = (w as f32 / iw as f32).max(h as f32 / ih as f32);
    let (cw, ch) = (((w as f32 / s) as u32).clamp(1, iw), ((h as f32 / s) as u32).clamp(1, ih));
    let crop = img.crop_imm((iw - cw) / 2, (ih - ch) / 2, cw, ch).to_rgba8();
    image::imageops::thumbnail(&crop, w, h)
}

/// Flou en boîte (horizontal puis vertical).
fn blur(b: &mut [u8], w: u32, h: u32, r: i32) {
    let (w, h) = (w as i32, h as i32);
    let mut tmp = b.to_vec();
    for pass in 0..2 {
        let (src, dst): (&[u8], &mut [u8]) = if pass == 0 { (&*b, &mut tmp) } else { (&tmp.clone(), b) };
        for y in 0..h {
            for x in 0..w {
                let mut acc = [0u32; 4];
                let mut n = 0;
                for d in -r..=r {
                    let (sx, sy) = if pass == 0 { ((x + d).clamp(0, w - 1), y) } else { (x, (y + d).clamp(0, h - 1)) };
                    let i = ((sy * w + sx) * 4) as usize;
                    for c in 0..4 { acc[c] += src[i + c] as u32; }
                    n += 1;
                }
                let o = ((y * w + x) * 4) as usize;
                for c in 0..4 { dst[o + c] = (acc[c] / n) as u8; }
            }
        }
    }
}
