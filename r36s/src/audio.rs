//! Audio : RTP Opus (48 kHz stéréo) → PCM → petit tampon lu par la carte son (SDL).
use crate::rtc::MediaSink;
use crate::video::parse_rtp;
use std::collections::VecDeque;
use std::sync::{Arc, Mutex};

pub const RATE: i32 = 48_000;
/// Au-delà de ce retard (en échantillons stéréo), on jette le surplus.
const MAX_FRAMES: usize = RATE as usize * 80 / 1000;
const KEEP_FRAMES: usize = RATE as usize * 30 / 1000;

#[derive(Default)]
pub struct Ring { pub q: Mutex<VecDeque<i16>> }

pub struct OpusSink {
    dec: opus::Decoder,
    pcm: Vec<i16>,
    ring: Arc<Ring>,
    last_seq: Option<u16>,
}

impl OpusSink {
    pub fn new(ring: Arc<Ring>) -> Result<Self, String> {
        let dec = opus::Decoder::new(RATE as u32, opus::Channels::Stereo).map_err(|e| e.to_string())?;
        Ok(OpusSink { dec, pcm: vec![0; 5760 * 2], ring, last_seq: None })
    }
}

impl MediaSink for OpusSink {
    fn rtp(&mut self, _track: i32, pkt: &[u8]) {
        let Some(r) = parse_rtp(pkt) else { return };
        if let Some(l) = self.last_seq {
            let d = r.seq.wrapping_sub(l);
            if d == 0 || d > 0x8000 { return; }
        }
        self.last_seq = Some(r.seq);
        if r.payload.is_empty() { return; }
        let Ok(n) = self.dec.decode(r.payload, &mut self.pcm, false) else { return };
        let mut q = self.ring.q.lock().unwrap();
        q.extend(&self.pcm[..n * 2]);
        if q.len() > MAX_FRAMES * 2 {
            let extra = q.len() - KEEP_FRAMES * 2;
            q.drain(..extra);
        }
    }
}

/// Lecture par SDL.
pub struct Output { pub ring: Arc<Ring>, pub volume: f32 }

impl sdl2::audio::AudioCallback for Output {
    type Channel = i16;
    fn callback(&mut self, out: &mut [i16]) {
        let mut q = self.ring.q.lock().unwrap();
        for s in out.iter_mut() {
            let v = q.pop_front().unwrap_or(0);
            *s = if self.volume >= 1.0 { v } else { (v as f32 * self.volume) as i16 };
        }
    }
}
