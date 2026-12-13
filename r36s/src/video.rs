//! Vidéo : RTP → unités d'accès H.264 (Annex B) → décodeur FFmpeg (fil dédié) → dernière image.
//!
//! Faible latence avant tout : on ne garde jamais qu'une image prête à afficher ; une perte de
//! paquet jette l'image en cours et on attend la prochaine image clé (demandée par PLI).
use crate::log;
use crate::rtc::{self, MediaSink};
use ffmpeg_sys_next as ff;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::mpsc::{Receiver, SyncSender, TrySendError, sync_channel};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

/// Une image YUV 4:2:0 décodée.
pub struct Frame {
    pub w: u32,
    pub h: u32,
    pub planes: [Vec<u8>; 3],
    pub pitch: [usize; 3],
}

#[derive(Default)]
pub struct Shared {
    pub frame: Mutex<Option<Frame>>,
    /// Le décodeur a vu une erreur : il faut une image clé.
    pub need_keyframe: AtomicBool,
    pub decoded: AtomicU64,
    pub dropped: AtomicU64,
    pub bytes: AtomicU64,
    pub decode_us: AtomicU64,
}

/// Champs utiles d'un paquet RTP.
pub struct Rtp<'a> {
    pub seq: u16,
    pub ts: u32,
    pub marker: bool,
    pub payload: &'a [u8],
}

pub fn parse_rtp(p: &[u8]) -> Option<Rtp<'_>> {
    if p.len() < 12 || p[0] >> 6 != 2 { return None; }
    let pt = p[1] & 0x7f;
    if (72..=79).contains(&pt) { return None; } // RTCP multiplexé
    let cc = (p[0] & 0x0f) as usize;
    let mut off = 12 + cc * 4;
    if p[0] & 0x10 != 0 {
        if p.len() < off + 4 { return None; }
        let len = u16::from_be_bytes([p[off + 2], p[off + 3]]) as usize;
        off += 4 + len * 4;
    }
    let mut end = p.len();
    if p[0] & 0x20 != 0 { end = end.checked_sub(*p.last()? as usize)?; }
    if off > end { return None; }
    Some(Rtp {
        seq: u16::from_be_bytes([p[2], p[3]]),
        ts: u32::from_be_bytes([p[4], p[5], p[6], p[7]]),
        marker: p[1] & 0x80 != 0,
        payload: &p[off..end],
    })
}

const START: [u8; 4] = [0, 0, 0, 1];

/// Dépaquetage H.264 (RFC 6184 : NAL simple, STAP-A, FU-A).
pub struct Depacketizer {
    buf: Vec<u8>,
    ts: Option<u32>,
    last_seq: Option<u16>,
    broken: bool,
    fu_active: bool,
    has_idr: bool,
    waiting_idr: bool,
    last_pli: Option<Instant>,
    out: SyncSender<Vec<u8>>,
    shared: Arc<Shared>,
}

impl Depacketizer {
    pub fn new(out: SyncSender<Vec<u8>>, shared: Arc<Shared>) -> Self {
        Depacketizer { buf: Vec::with_capacity(256 * 1024), ts: None, last_seq: None, broken: false, fu_active: false,
            has_idr: false, waiting_idr: true, last_pli: None, out, shared }
    }

    fn ask_keyframe(&mut self, track: i32) {
        if self.last_pli.is_none_or(|t| t.elapsed() > Duration::from_millis(300)) {
            self.last_pli = Some(Instant::now());
            rtc::request_keyframe(track);
        }
    }

    fn nal(&mut self, n: &[u8]) {
        if n.is_empty() { return; }
        if n[0] & 0x1f == 5 { self.has_idr = true; }
        self.buf.extend_from_slice(&START);
        self.buf.extend_from_slice(n);
    }

    fn finish(&mut self, track: i32) {
        let broken = std::mem::take(&mut self.broken) || self.fu_active;
        let idr = std::mem::take(&mut self.has_idr);
        self.fu_active = false;
        let mut au = std::mem::take(&mut self.buf);
        self.buf.reserve(256 * 1024);
        if au.is_empty() { return; }
        if broken {
            self.waiting_idr = true;
            self.shared.dropped.fetch_add(1, Ordering::Relaxed);
            self.ask_keyframe(track);
            return;
        }
        if self.waiting_idr {
            if !idr { self.shared.dropped.fetch_add(1, Ordering::Relaxed); self.ask_keyframe(track); return; }
            self.waiting_idr = false;
        }
        au.extend_from_slice(&[0u8; 64]); // AV_INPUT_BUFFER_PADDING_SIZE
        match self.out.try_send(au) {
            Ok(()) => {}
            Err(TrySendError::Full(_)) => {
                // décodeur débordé : l'image suivante dépendrait de celle-ci, on repart d'une image clé
                self.waiting_idr = true;
                self.shared.dropped.fetch_add(1, Ordering::Relaxed);
                self.ask_keyframe(track);
            }
            Err(TrySendError::Disconnected(_)) => {}
        }
    }
}

impl MediaSink for Depacketizer {
    fn rtp(&mut self, track: i32, pkt: &[u8]) {
        let Some(r) = parse_rtp(pkt) else { return };
        self.shared.bytes.fetch_add(pkt.len() as u64, Ordering::Relaxed);
        if let Some(l) = self.last_seq {
            let d = r.seq.wrapping_sub(l);
            if d == 0 || d > 0x8000 { return; } // doublon ou paquet en retard
            if d != 1 { self.broken = true; }
        }
        self.last_seq = Some(r.seq);
        if self.shared.need_keyframe.swap(false, Ordering::Relaxed) { self.waiting_idr = true; self.ask_keyframe(track); }
        // nouvel horodatage sans marqueur reçu : l'image précédente est incomplète
        if self.ts.is_some_and(|t| t != r.ts) && !self.buf.is_empty() { self.broken = true; self.finish(track); }
        self.ts = Some(r.ts);
        let p = r.payload;
        if p.is_empty() { return; }
        match p[0] & 0x1f {
            1..=23 => self.nal(p),
            24 => {
                let mut i = 1;
                while i + 2 <= p.len() {
                    let n = u16::from_be_bytes([p[i], p[i + 1]]) as usize;
                    i += 2;
                    if i + n > p.len() { self.broken = true; break; }
                    self.nal(&p[i..i + n]);
                    i += n;
                }
            }
            28 if p.len() > 2 => {
                let fu = p[1];
                if fu & 0x80 != 0 {
                    let hdr = (p[0] & 0xe0) | (fu & 0x1f);
                    if hdr & 0x1f == 5 { self.has_idr = true; }
                    self.buf.extend_from_slice(&START);
                    self.buf.push(hdr);
                    self.fu_active = true;
                } else if !self.fu_active {
                    self.broken = true;
                }
                if self.fu_active { self.buf.extend_from_slice(&p[2..]); }
                if fu & 0x40 != 0 { self.fu_active = false; }
            }
            _ => {}
        }
        if r.marker { self.finish(track); }
    }
}

/// Lance le fil du décodeur ; renvoie l'entrée des unités d'accès.
pub fn spawn_decoder(shared: Arc<Shared>) -> SyncSender<Vec<u8>> {
    let (tx, rx) = sync_channel::<Vec<u8>>(8);
    std::thread::Builder::new().name("decodeur".into()).spawn(move || unsafe { decode_loop(rx, shared) }).unwrap();
    tx
}

unsafe fn decode_loop(rx: Receiver<Vec<u8>>, shared: Arc<Shared>) {
    unsafe {
        let codec = ff::avcodec_find_decoder(ff::AVCodecID::AV_CODEC_ID_H264);
        if codec.is_null() { log!("décodeur H.264 introuvable"); return; }
        let ctx = ff::avcodec_alloc_context3(codec);
        (*ctx).flags |= ff::AV_CODEC_FLAG_LOW_DELAY as i32;
        (*ctx).flags2 |= ff::AV_CODEC_FLAG2_FAST as i32;
        // fils par tranches seulement : les fils par images ajoutent des images de retard
        let threads = std::env::var("JG_DECODE_THREADS").ok().and_then(|s| s.parse().ok()).unwrap_or(2);
        (*ctx).thread_count = threads;
        (*ctx).thread_type = ff::FF_THREAD_SLICE as i32;
        if ff::avcodec_open2(ctx, codec, std::ptr::null_mut()) < 0 { log!("ouverture du décodeur impossible"); return; }
        let pkt = ff::av_packet_alloc();
        let frame = ff::av_frame_alloc();
        let mut logged = false;
        for mut au in rx {
            let t0 = Instant::now();
            let size = au.len() - 64;
            (*pkt).data = au.as_mut_ptr();
            (*pkt).size = size as i32;
            if ff::avcodec_send_packet(ctx, pkt) < 0 {
                shared.need_keyframe.store(true, Ordering::Relaxed);
                continue;
            }
            while ff::avcodec_receive_frame(ctx, frame) >= 0 {
                let f = &*frame;
                if f.decode_error_flags != 0 { shared.need_keyframe.store(true, Ordering::Relaxed); }
                let fmt = f.format;
                if fmt != ff::AVPixelFormat::AV_PIX_FMT_YUV420P as i32 && fmt != ff::AVPixelFormat::AV_PIX_FMT_YUVJ420P as i32 {
                    if !logged { log!("format d'image non géré : {fmt}"); logged = true; }
                    ff::av_frame_unref(frame);
                    continue;
                }
                let (w, h) = (f.width as u32, f.height as u32);
                if !logged { log!("première image : {w}x{h}"); logged = true; }
                let rows = [h as usize, h.div_ceil(2) as usize, h.div_ceil(2) as usize];
                // réutilise les tampons de l'image précédente si elle n'a pas été affichée
                let old = shared.frame.lock().unwrap().take();
                let mut out = old.filter(|o| o.w == w && o.h == h).unwrap_or(Frame { w, h, planes: Default::default(), pitch: [0; 3] });
                for i in 0..3 {
                    let pitch = f.linesize[i] as usize;
                    let len = pitch * rows[i];
                    out.pitch[i] = pitch;
                    out.planes[i].clear();
                    out.planes[i].extend_from_slice(std::slice::from_raw_parts(f.data[i], len));
                }
                *shared.frame.lock().unwrap() = Some(out);
                shared.decoded.fetch_add(1, Ordering::Relaxed);
                ff::av_frame_unref(frame);
            }
            shared.decode_us.fetch_add(t0.elapsed().as_micros() as u64, Ordering::Relaxed);
        }
        let mut f = frame; ff::av_frame_free(&mut f);
        let mut p = pkt; ff::av_packet_free(&mut p);
        let mut c = ctx; ff::avcodec_free_context(&mut c);
    }
}
