//! Une partie : deux connexions Selkies (peer 1 = vidéo + canal de données, peer 3 = audio),
//! pilotées depuis le fil principal par `poll()`.
use crate::audio::{OpusSink, Ring};
use crate::rtc::{self, Ctx, Peer, RtcEvent};
use crate::signal::{self, Signal, SignalEvent};
use crate::video::{self, Depacketizer, Shared};
use crate::log;
use base64::Engine;
use serde_json::{json, Value};
use std::sync::mpsc::{Receiver, Sender, SyncSender, channel};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

#[derive(Clone)]
pub struct Settings {
    pub resolution: String,
    pub fps: u32,
    /// 0 = automatique (on n'envoie pas vb).
    pub bitrate_kbps: u32,
}

struct Conn {
    peer: i32,
    pc: Peer,
    sig: Signal,
    got_hello: bool,
    remote_set: bool,
    mids: Vec<String>,
    pending: Vec<(String, Option<String>)>,
}

pub struct Stream {
    prefix: String,
    ice: Vec<String>,
    settings: Settings,
    rtc_tx: Sender<(i32, RtcEvent)>,
    rtc_rx: Receiver<(i32, RtcEvent)>,
    sig_tx: Sender<(i32, SignalEvent)>,
    sig_rx: Receiver<(i32, SignalEvent)>,
    conns: Vec<Conn>,
    retry_at: Vec<(i32, Instant)>,
    failing_since: Option<Instant>,
    retries: u32,
    pub video: Arc<Shared>,
    pub audio: Arc<Ring>,
    decoder: SyncSender<Vec<u8>>,
    dc: Option<i32>,
    pub status: String,
    pub connected: bool,
    pub fatal: Option<String>,
    pub slot_taken: bool,
    /// Le canal vient de s'ouvrir : les manettes doivent se rebrancher.
    pub channel_reopened: bool,
    last_stats: Instant,
    last_counts: (u64, u64, u64, u64),
}

impl Stream {
    pub fn new(prefix: String, ice: Vec<String>, settings: Settings) -> Stream {
        let (rtc_tx, rtc_rx) = channel();
        let (sig_tx, sig_rx) = channel();
        let video = Arc::new(Shared::default());
        let decoder = video::spawn_decoder(video.clone());
        Stream {
            prefix, ice, settings, rtc_tx, rtc_rx, sig_tx, sig_rx, conns: Vec::new(), retry_at: Vec::new(),
            failing_since: None, retries: 0, video, audio: Arc::new(Ring::default()), decoder, dc: None,
            status: "Connexion au stream…".into(), connected: false, fatal: None, slot_taken: false,
            channel_reopened: false, last_stats: Instant::now(), last_counts: (0, 0, 0, 0),
        }
    }

    pub fn start(&mut self) {
        log!("stream : {}", self.prefix);
        self.connect(1);
        self.connect(3);
    }

    /// « Reconnecter » : nouvelles connexions vidéo et audio, même partie.
    pub fn reconnect(&mut self) {
        log!("reconnexion du stream");
        self.conns.clear();
        self.retry_at.clear();
        self.dc = None;
        self.connected = false;
        self.fatal = None;
        self.failing_since = None;
        self.retries = 0;
        self.status = "Reconnexion au stream…".into();
        self.connect(1);
        self.connect(3);
    }

    fn signalling_url(&self) -> String {
        format!("{}/webrtc/signalling/", self.prefix.replacen("http", "ws", 1))
    }

    fn connect(&mut self, peer: i32) {
        self.conns.retain(|c| c.peer != peer);
        if peer == 1 { self.dc = None; }
        let ctx = Ctx {
            peer,
            tx: self.rtc_tx.clone(),
            video: (peer == 1).then(|| Mutex::new(Box::new(Depacketizer::new(self.decoder.clone(), self.video.clone())) as Box<dyn rtc::MediaSink>)),
            audio: if peer == 3 {
                match OpusSink::new(self.audio.clone()) {
                    Ok(s) => Some(Mutex::new(Box::new(s) as Box<dyn rtc::MediaSink>)),
                    Err(e) => { log!("Opus : {e}"); None }
                }
            } else { None },
        };
        let pc = match Peer::new(&self.ice, ctx) {
            Ok(p) => p,
            Err(e) => { self.fatal = Some(e); return; }
        };
        let meta = json!({"res": self.settings.resolution, "scale": 1}).to_string();
        let hello = format!("HELLO {peer} {}", base64::engine::general_purpose::STANDARD.encode(meta));
        let url = self.signalling_url();
        log!("[peer {peer}] WebSocket {url}");
        let sig = signal::spawn(url, peer, hello, self.sig_tx.clone());
        self.conns.push(Conn { peer, pc, sig, got_hello: false, remote_set: false, mids: Vec::new(), pending: Vec::new() });
    }

    fn conn(&mut self, peer: i32) -> Option<&mut Conn> { self.conns.iter_mut().find(|c| c.peer == peer) }

    /// Une connexion est tombée : on la refait (3 min au plus pour la vidéo).
    fn retry(&mut self, peer: i32, reason: &str, delay: Duration) {
        if self.retry_at.iter().any(|(p, _)| *p == peer) { return; }
        self.conns.retain(|c| c.peer != peer);
        if peer == 1 {
            self.connected = false;
            self.dc = None;
            self.retries += 1;
            let since = *self.failing_since.get_or_insert_with(Instant::now);
            if since.elapsed() > Duration::from_secs(180) {
                self.fatal = Some(format!("Connexion au stream impossible ({reason})"));
                return;
            }
            self.status = if self.retries < 4 { "Démarrage du stream…".into() } else { "Reconnexion au stream…".into() };
        }
        log!("[peer {peer}] nouvel essai dans {} ms ({reason})", delay.as_millis());
        self.retry_at.push((peer, Instant::now() + delay));
    }

    pub fn poll(&mut self) {
        let now = Instant::now();
        let due: Vec<i32> = self.retry_at.iter().filter(|(_, t)| *t <= now).map(|(p, _)| *p).collect();
        self.retry_at.retain(|(_, t)| *t > now);
        for p in due { self.connect(p); }

        while let Ok((peer, ev)) = self.sig_rx.try_recv() { self.on_signal(peer, ev); }
        while let Ok((peer, ev)) = self.rtc_rx.try_recv() { self.on_rtc(peer, ev); }

        if self.connected && self.last_stats.elapsed() > Duration::from_secs(5) { self.log_stats(); }
    }

    fn on_signal(&mut self, peer: i32, ev: SignalEvent) {
        match ev {
            SignalEvent::Text(t) => self.on_signal_text(peer, &t),
            SignalEvent::Closed(code, reason) => {
                let hello = self.conn(peer).map(|c| c.got_hello).unwrap_or(true);
                log!("[peer {peer}] WebSocket fermé ({code} {reason})");
                if !hello && code != 0 && (code == 1000 || code == 1002 || reason.contains("uid")) {
                    // Selkies refuse un 2e écran sur la même place
                    if peer == 1 { self.slot_taken = true; self.status = "La partie est affichée sur un autre écran".into(); }
                    self.retry(peer, "place prise", Duration::from_secs(5));
                } else {
                    let d = Duration::from_millis((1500 + 500 * self.retries as u64).min(5000));
                    self.retry(peer, &format!("connexion fermée ({code})"), d);
                }
            }
        }
    }

    fn on_signal_text(&mut self, peer: i32, t: &str) {
        if t == "HELLO" {
            if let Some(c) = self.conn(peer) { c.got_hello = true; }
            log!("[peer {peer}] enregistré");
            if peer == 1 { self.slot_taken = false; self.retries = 0; self.failing_since = None; self.status = "En attente du flux…".into(); }
            return;
        }
        if t.starts_with("ERROR") { log!("[peer {peer}] serveur : {t}"); return; }
        let Ok(v) = serde_json::from_str::<Value>(t) else { log!("[peer {peer}] message inconnu : {}", &t[..t.len().min(120)]); return };
        if let Some(sdp) = v.get("sdp") {
            if sdp["type"] != "offer" { return; }
            let body = sdp["sdp"].as_str().unwrap_or("").to_string();
            log!("[peer {peer}] offre reçue");
            let Some(c) = self.conn(peer) else { return };
            c.mids = body.lines().filter_map(|l| l.trim().strip_prefix("a=mid:").map(String::from)).collect();
            if let Err(e) = c.pc.set_remote(&body, "offer") { log!("[peer {peer}] {e}"); return; }
            c.remote_set = true;
            for (cand, mid) in std::mem::take(&mut c.pending) { c.pc.add_candidate(&cand, mid.as_deref()); }
        } else if let Some(ice) = v.get("ice") {
            let cand = ice["candidate"].as_str().unwrap_or("").to_string();
            if cand.is_empty() { return; }
            let Some(c) = self.conn(peer) else { return };
            let mid = ice["sdpMid"].as_str().map(String::from).or_else(|| {
                ice["sdpMLineIndex"].as_u64().and_then(|i| c.mids.get(i as usize).cloned())
            });
            if c.remote_set { c.pc.add_candidate(&cand, mid.as_deref()); } else { c.pending.push((cand, mid)); }
        }
    }

    fn on_rtc(&mut self, peer: i32, ev: RtcEvent) {
        match ev {
            RtcEvent::LocalDescription { sdp, kind } => {
                if kind != "answer" { return; }
                let munged = munge_answer(&sdp);
                if let Some(c) = self.conn(peer) {
                    c.sig.send(json!({"sdp": {"type": "answer", "sdp": munged}}).to_string());
                    log!("[peer {peer}] réponse envoyée");
                }
            }
            RtcEvent::LocalCandidate { cand, mid } => {
                if let Some(c) = self.conn(peer) {
                    let idx = c.mids.iter().position(|m| *m == mid).unwrap_or(0);
                    c.sig.send(json!({"ice": {"candidate": cand, "sdpMid": mid, "sdpMLineIndex": idx}}).to_string());
                }
            }
            RtcEvent::State(s) => {
                log!("[peer {peer}] état {}", ["nouveau", "connexion", "connecté", "déconnecté", "échec", "fermé"].get(s as usize).unwrap_or(&"?"));
                match s {
                    2 => {
                        if peer == 1 {
                            self.connected = true;
                            self.status = "Connecté".into();
                            if let Some((l, r)) = self.conn(1).and_then(|c| c.pc.selected_pair()) { log!("réseau : {l} ⇄ {r}"); }
                        }
                    }
                    3 => if peer == 1 { self.status = "Connexion instable…".into(); },
                    4 => self.retry(peer, "ICE en échec", Duration::from_millis(1500)),
                    _ => {}
                }
            }
            RtcEvent::ChannelOpen(dc) if peer == 1 => {
                if self.dc == Some(dc) { return; }
                self.dc = Some(dc);
                log!("canal de données ouvert");
                let s = self.settings.clone();
                self.send(&format!("r,{}", s.resolution));
                self.send("s,1");
                if s.fps > 0 { self.send(&format!("_arg_fps,{}", s.fps)); }
                if s.bitrate_kbps > 0 { self.send(&format!("vb,{}", s.bitrate_kbps)); }
                self.channel_reopened = true;
            }
            RtcEvent::ChannelMessage(t) if peer == 1 => {
                let Ok(v) = serde_json::from_str::<Value>(&t) else { return };
                match v["type"].as_str() {
                    Some("ping") => {
                        let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_secs_f64();
                        self.send(&format!("pong,{now:.3}"));
                    }
                    Some("system") => if let Some(a) = v["data"]["action"].as_str() { log!("système : {a}"); },
                    _ => {}
                }
            }
            RtcEvent::ChannelClosed if peer == 1 => { log!("canal de données fermé"); self.dc = None; }
            _ => {}
        }
    }

    /// Message Selkies sur le canal de données (manettes, réglages).
    pub fn send(&self, text: &str) {
        if let Some(dc) = self.dc { rtc::send_text(dc, text); }
    }

    pub fn channel_ready(&self) -> bool { self.dc.is_some() }

    fn log_stats(&mut self) {
        use std::sync::atomic::Ordering::Relaxed;
        let dt = self.last_stats.elapsed().as_secs_f64();
        self.last_stats = Instant::now();
        let v = &self.video;
        let now = (v.decoded.load(Relaxed), v.dropped.load(Relaxed), v.bytes.load(Relaxed), v.decode_us.load(Relaxed));
        let (d0, x0, b0, u0) = self.last_counts;
        let frames = now.0 - d0;
        log!("vidéo : {:.1} i/s, {:.2} Mbit/s, {} images jetées, décodage {:.1} ms/image, audio en attente {} ms",
            frames as f64 / dt, (now.2 - b0) as f64 * 8.0 / dt / 1e6, now.1 - x0,
            if frames > 0 { (now.3 - u0) as f64 / frames as f64 / 1000.0 } else { 0.0 },
            self.audio.q.lock().unwrap().len() / 2 / 48);
        self.last_counts = now;
    }
}

/// Mêmes retouches de SDP que le client web de Selkies (webrtc.js).
pub fn munge_answer(sdp: &str) -> String {
    let mut s = sdp.to_string();
    if !s.contains("sps-pps-idr-in-keyframe=1") && s.contains("packetization-mode=") {
        s = if let Some(i) = s.find("sps-pps-idr-in-keyframe=") {
            let end = s[i..].find(|c: char| c == ';' || c == '\r' || c == '\n').map(|e| i + e).unwrap_or(s.len());
            format!("{}sps-pps-idr-in-keyframe=1{}", &s[..i], &s[end..])
        } else {
            s.replace("packetization-mode=", "sps-pps-idr-in-keyframe=1;packetization-mode=")
        };
    }
    if !s.contains("multiopus") && s.contains("useinbandfec=") {
        if !s.contains("stereo=1") { s = s.replace("stereo=0", "stereo=1"); if !s.contains("stereo=1") { s = s.replace("useinbandfec=", "stereo=1;useinbandfec="); } }
        if !s.contains("minptime=10") { s = s.replace("useinbandfec=", "minptime=10;useinbandfec="); }
    }
    s
}
