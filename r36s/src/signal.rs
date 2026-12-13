//! WebSocket de signalisation Selkies (relayé par l'agent : /s/<jeton>/webrtc/signalling/).
//! Un fil par connexion : il lit le WebSocket et envoie ce que le fil principal lui confie.
use crate::log;
use std::io::ErrorKind;
use std::net::TcpStream;
use std::sync::mpsc::{Receiver, Sender, TryRecvError, channel};
use std::time::Duration;
use tungstenite::stream::MaybeTlsStream;
use tungstenite::{Message, WebSocket};

#[derive(Debug)]
pub enum SignalEvent {
    Text(String),
    /// Fermé : (code, raison). code 0 = échec de connexion.
    Closed(u16, String),
}

pub struct Signal { out: Sender<Option<String>> }

impl Signal {
    pub fn send(&self, text: String) { let _ = self.out.send(Some(text)); }
    pub fn close(&self) { let _ = self.out.send(None); }
}

impl Drop for Signal { fn drop(&mut self) { self.close(); } }

pub fn spawn(url: String, peer: i32, hello: String, tx: Sender<(i32, SignalEvent)>) -> Signal {
    let (out, rx) = channel();
    std::thread::Builder::new().name(format!("signal-{peer}")).spawn(move || run(url, peer, hello, tx, rx)).unwrap();
    Signal { out }
}

fn set_timeout(ws: &mut WebSocket<MaybeTlsStream<TcpStream>>) {
    let t = Some(Duration::from_millis(15));
    match ws.get_mut() {
        MaybeTlsStream::Plain(s) => { let _ = s.set_read_timeout(t); }
        MaybeTlsStream::Rustls(s) => { let _ = s.get_mut().set_read_timeout(t); }
        _ => {}
    }
}

fn run(url: String, peer: i32, hello: String, tx: Sender<(i32, SignalEvent)>, rx: Receiver<Option<String>>) {
    let (mut ws, _) = match tungstenite::connect(url.as_str()) {
        Ok(x) => x,
        Err(e) => { let _ = tx.send((peer, SignalEvent::Closed(0, e.to_string()))); return; }
    };
    set_timeout(&mut ws);
    if let Err(e) = ws.send(Message::text(hello)) {
        let _ = tx.send((peer, SignalEvent::Closed(0, e.to_string())));
        return;
    }
    let mut last_ping = std::time::Instant::now();
    loop {
        loop {
            match rx.try_recv() {
                Ok(Some(t)) => { if let Err(e) = ws.send(Message::text(t)) { log!("[peer {peer}] envoi : {e}"); } }
                Ok(None) | Err(TryRecvError::Disconnected) => { let _ = ws.close(None); let _ = ws.flush(); return; }
                Err(TryRecvError::Empty) => break,
            }
        }
        if last_ping.elapsed() > Duration::from_secs(20) {
            last_ping = std::time::Instant::now();
            let _ = ws.send(Message::Ping(Vec::new().into()));
        }
        match ws.read() {
            Ok(Message::Text(t)) => { let _ = tx.send((peer, SignalEvent::Text(t.to_string()))); }
            Ok(Message::Close(f)) => {
                let (code, reason) = f.map(|f| (u16::from(f.code), f.reason.to_string())).unwrap_or((1000, String::new()));
                let _ = tx.send((peer, SignalEvent::Closed(code, reason)));
                return;
            }
            Ok(_) => {}
            Err(tungstenite::Error::Io(e)) if matches!(e.kind(), ErrorKind::WouldBlock | ErrorKind::TimedOut) => {}
            Err(e) => {
                let _ = tx.send((peer, SignalEvent::Closed(1006, e.to_string())));
                return;
            }
        }
    }
}
