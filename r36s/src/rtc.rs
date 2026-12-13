//! Couche fine au-dessus de l'API C de libdatachannel.
//!
//! Les rappels arrivent sur les fils de libdatachannel : les événements de connexion partent au
//! fil principal par un canal ; les paquets RTP vont directement au traitement média (vidéo :
//! dépaquetage H.264 → fil du décodeur ; audio : décodage Opus → tampon de la carte son).
use crate::log;
use datachannel_sys as sys;
use std::ffi::{c_char, c_int, c_void, CStr, CString};
use std::sync::mpsc::Sender;
use std::sync::Mutex;

#[derive(Debug)]
pub enum RtcEvent {
    LocalDescription { sdp: String, kind: String },
    LocalCandidate { cand: String, mid: String },
    State(i32),
    ChannelOpen(i32),
    ChannelMessage(String),
    ChannelClosed,
}

/// Ce qu'une connexion fait des paquets RTP reçus.
pub trait MediaSink: Send {
    /// `track` sert à demander une image clé (rtcRequestKeyframe).
    fn rtp(&mut self, track: i32, pkt: &[u8]);
}

pub struct Ctx {
    pub peer: i32,
    pub tx: Sender<(i32, RtcEvent)>,
    pub video: Option<Mutex<Box<dyn MediaSink>>>,
    pub audio: Option<Mutex<Box<dyn MediaSink>>>,
}

pub struct Peer {
    pub pc: c_int,
    ctx: *mut Ctx,
}

// Le pointeur de contexte n'est lu que par les rappels (Ctx est Sync) ; Peer ne vit que sur le fil principal.
unsafe impl Send for Peer {}

pub fn init_logger() {
    let level = match std::env::var("JG_RTC_LOG").as_deref() {
        Ok("debug") => sys::rtcLogLevel_RTC_LOG_DEBUG,
        Ok("info") => sys::rtcLogLevel_RTC_LOG_INFO,
        _ => sys::rtcLogLevel_RTC_LOG_WARNING,
    };
    unsafe { sys::rtcInitLogger(level, Some(log_cb)) };
}

unsafe extern "C" fn log_cb(_level: sys::rtcLogLevel, msg: *const c_char) {
    log!("rtc: {}", unsafe { cstr(msg) });
}

unsafe fn cstr(p: *const c_char) -> String {
    if p.is_null() { String::new() } else { unsafe { CStr::from_ptr(p) }.to_string_lossy().into_owned() }
}

unsafe fn ctx<'a>(ptr: *mut c_void) -> Option<&'a Ctx> {
    if ptr.is_null() { None } else { Some(unsafe { &*(ptr as *const Ctx) }) }
}

fn emit(c: &Ctx, e: RtcEvent) { let _ = c.tx.send((c.peer, e)); }

unsafe extern "C" fn desc_cb(_pc: c_int, sdp: *const c_char, kind: *const c_char, ptr: *mut c_void) {
    if let Some(c) = unsafe { ctx(ptr) } {
        emit(c, RtcEvent::LocalDescription { sdp: unsafe { cstr(sdp) }, kind: unsafe { cstr(kind) } });
    }
}

unsafe extern "C" fn cand_cb(_pc: c_int, cand: *const c_char, mid: *const c_char, ptr: *mut c_void) {
    if let Some(c) = unsafe { ctx(ptr) } {
        emit(c, RtcEvent::LocalCandidate { cand: unsafe { cstr(cand) }, mid: unsafe { cstr(mid) } });
    }
}

unsafe extern "C" fn state_cb(_pc: c_int, state: sys::rtcState, ptr: *mut c_void) {
    if let Some(c) = unsafe { ctx(ptr) } { emit(c, RtcEvent::State(state as i32)); }
}

unsafe extern "C" fn dc_cb(_pc: c_int, dc: c_int, ptr: *mut c_void) {
    unsafe {
        sys::rtcSetUserPointer(dc, ptr);
        sys::rtcSetOpenCallback(dc, Some(dc_open_cb));
        sys::rtcSetClosedCallback(dc, Some(dc_closed_cb));
        sys::rtcSetMessageCallback(dc, Some(dc_msg_cb));
        // il a pu s'ouvrir avant qu'on pose le rappel
        if sys::rtcIsOpen(dc) { dc_open_cb(dc, ptr); }
    }
}

unsafe extern "C" fn dc_open_cb(dc: c_int, ptr: *mut c_void) {
    if let Some(c) = unsafe { ctx(ptr) } { emit(c, RtcEvent::ChannelOpen(dc)); }
}

unsafe extern "C" fn dc_closed_cb(_dc: c_int, ptr: *mut c_void) {
    if let Some(c) = unsafe { ctx(ptr) } { emit(c, RtcEvent::ChannelClosed); }
}

unsafe extern "C" fn dc_msg_cb(_dc: c_int, msg: *const c_char, size: c_int, ptr: *mut c_void) {
    let Some(c) = (unsafe { ctx(ptr) }) else { return };
    let text = if size < 0 {
        unsafe { cstr(msg) }
    } else {
        String::from_utf8_lossy(unsafe { std::slice::from_raw_parts(msg as *const u8, size as usize) }).into_owned()
    };
    emit(c, RtcEvent::ChannelMessage(text));
}

unsafe extern "C" fn track_cb(_pc: c_int, tr: c_int, ptr: *mut c_void) {
    unsafe {
        sys::rtcSetUserPointer(tr, ptr);
        let mut buf = vec![0 as c_char; 8192];
        let n = sys::rtcGetTrackDescription(tr, buf.as_mut_ptr(), buf.len() as c_int);
        let desc = if n > 0 { cstr(buf.as_ptr()) } else { String::new() };
        let video = desc.starts_with("m=video") || desc.contains("\nm=video");
        log!("piste {} reçue", if video { "vidéo" } else { "audio" });
        // rapports de réception + demandes d'image clé (PLI)
        sys::rtcChainRtcpReceivingSession(tr);
        sys::rtcSetMessageCallback(tr, Some(if video { video_cb } else { audio_cb }));
    }
}

unsafe extern "C" fn video_cb(tr: c_int, msg: *const c_char, size: c_int, ptr: *mut c_void) {
    let Some(c) = (unsafe { ctx(ptr) }) else { return };
    if size <= 0 { return; }
    if let Some(m) = &c.video {
        let pkt = unsafe { std::slice::from_raw_parts(msg as *const u8, size as usize) };
        m.lock().unwrap().rtp(tr, pkt);
    }
}

unsafe extern "C" fn audio_cb(tr: c_int, msg: *const c_char, size: c_int, ptr: *mut c_void) {
    let Some(c) = (unsafe { ctx(ptr) }) else { return };
    if size <= 0 { return; }
    if let Some(m) = &c.audio {
        let pkt = unsafe { std::slice::from_raw_parts(msg as *const u8, size as usize) };
        m.lock().unwrap().rtp(tr, pkt);
    }
}

pub fn request_keyframe(track: i32) { unsafe { sys::rtcRequestKeyframe(track); } }

impl Peer {
    pub fn new(ice: &[String], ctx: Ctx) -> Result<Peer, String> {
        let owned: Vec<CString> = ice.iter().filter_map(|s| CString::new(s.as_str()).ok()).collect();
        let mut ptrs: Vec<*const c_char> = owned.iter().map(|s| s.as_ptr()).collect();
        let mut cfg: sys::rtcConfiguration = unsafe { std::mem::zeroed() };
        cfg.iceServers = ptrs.as_mut_ptr();
        cfg.iceServersCount = ptrs.len() as c_int;
        let pc = unsafe { sys::rtcCreatePeerConnection(&cfg) };
        if pc < 0 { return Err(format!("rtcCreatePeerConnection : {pc}")); }
        let raw = Box::into_raw(Box::new(ctx));
        unsafe {
            sys::rtcSetUserPointer(pc, raw as *mut c_void);
            sys::rtcSetLocalDescriptionCallback(pc, Some(desc_cb));
            sys::rtcSetLocalCandidateCallback(pc, Some(cand_cb));
            sys::rtcSetStateChangeCallback(pc, Some(state_cb));
            sys::rtcSetDataChannelCallback(pc, Some(dc_cb));
            sys::rtcSetTrackCallback(pc, Some(track_cb));
        }
        Ok(Peer { pc, ctx: raw })
    }

    /// Offre du serveur : libdatachannel produit la réponse tout seul (rappel LocalDescription).
    pub fn set_remote(&self, sdp: &str, kind: &str) -> Result<(), String> {
        let s = CString::new(sdp).map_err(|e| e.to_string())?;
        let k = CString::new(kind).unwrap();
        let r = unsafe { sys::rtcSetRemoteDescription(self.pc, s.as_ptr(), k.as_ptr()) };
        if r < 0 { Err(format!("rtcSetRemoteDescription : {r}")) } else { Ok(()) }
    }

    pub fn add_candidate(&self, cand: &str, mid: Option<&str>) {
        let Ok(c) = CString::new(cand) else { return };
        let m = mid.and_then(|m| CString::new(m).ok());
        let r = unsafe { sys::rtcAddRemoteCandidate(self.pc, c.as_ptr(), m.as_ref().map_or(std::ptr::null(), |m| m.as_ptr())) };
        if r < 0 { log!("candidat refusé ({r}) : {cand}"); }
    }

    /// Paire de candidats retenue (diagnostic).
    pub fn selected_pair(&self) -> Option<(String, String)> {
        let mut l = vec![0 as c_char; 256];
        let mut r = vec![0 as c_char; 256];
        let n = unsafe { sys::rtcGetSelectedCandidatePair(self.pc, l.as_mut_ptr(), 256, r.as_mut_ptr(), 256) };
        if n < 0 { return None; }
        unsafe { Some((cstr(l.as_ptr()), cstr(r.as_ptr()))) }
    }
}

/// Message texte sur un canal de données.
pub fn send_text(dc: i32, text: &str) -> bool {
    let Ok(c) = CString::new(text) else { return false };
    unsafe { sys::rtcSendMessage(dc, c.as_ptr(), -1) >= 0 }
}

impl Drop for Peer {
    fn drop(&mut self) {
        unsafe {
            sys::rtcClosePeerConnection(self.pc);
            sys::rtcDeletePeerConnection(self.pc);
        }
        // un rappel peut encore tourner sur un fil de libdatachannel : on libère le contexte plus tard
        let raw = self.ctx as usize;
        std::thread::spawn(move || {
            std::thread::sleep(std::time::Duration::from_secs(3));
            drop(unsafe { Box::from_raw(raw as *mut Ctx) });
        });
    }
}
