//! A WebSocket with its own thread-free turn: write what's waiting, read what's there. Goes
//! through `HTTPS_PROXY` / `ALL_PROXY` (http:// or socks5://) when set, as the rest of Harf does.

use std::io::{Read, Write};
use std::net::{TcpStream, ToSocketAddrs};
use std::sync::Arc;
use std::time::Duration;

use tungstenite::{Message, WebSocket, stream::MaybeTlsStream};

pub struct Socket(WebSocket<MaybeTlsStream<TcpStream>>);

pub enum Got {
    Text(String),
    Nothing,
    Closed(String),
}

const CONNECT: Duration = Duration::from_secs(8);

fn tcp(host: &str, port: u16) -> Result<TcpStream, String> {
    let mut last = format!("{host} has no address");
    for addr in (host, port).to_socket_addrs().map_err(|e| e.to_string())? {
        match TcpStream::connect_timeout(&addr, CONNECT) {
            Ok(s) => return Ok(s),
            Err(e) => last = e.to_string(),
        }
    }
    Err(last)
}

fn proxy() -> Option<(bool, String, u16)> {
    let var = ["HTTPS_PROXY", "https_proxy", "ALL_PROXY", "all_proxy"].iter().find_map(|v| std::env::var(v).ok().filter(|s| !s.is_empty()))?;
    let (scheme, rest) = var.split_once("://").unwrap_or(("http", &var));
    let rest = rest.trim_end_matches('/');
    let rest = rest.rsplit_once('@').map_or(rest, |(_, r)| r);
    let (host, port) = rest.rsplit_once(':')?;
    Some((scheme.starts_with("socks"), host.into(), port.parse().ok()?))
}

/// A connection to the host, through the proxy if there is one.
fn route(host: &str, port: u16, tls: bool) -> Result<TcpStream, String> {
    let Some((socks, phost, pport)) = proxy().filter(|_| tls) else { return tcp(host, port) };
    let mut s = tcp(&phost, pport).map_err(|e| format!("proxy: {e}"))?;
    s.set_read_timeout(Some(CONNECT)).ok();
    let io = |e: std::io::Error| format!("proxy: {e}");
    if socks {
        s.write_all(&[5, 1, 0]).map_err(io)?;
        let mut hello = [0; 2];
        s.read_exact(&mut hello).map_err(io)?;
        if hello != [5, 0] {
            return Err("proxy: it wants a password".into());
        }
        let mut ask = vec![5, 1, 0, 3, u8::try_from(host.len()).map_err(|_| "proxy: long name")?];
        ask.extend(host.as_bytes());
        ask.extend(port.to_be_bytes());
        s.write_all(&ask).map_err(io)?;
        let mut head = [0; 4];
        s.read_exact(&mut head).map_err(io)?;
        if head[1] != 0 {
            return Err(format!("proxy: refused ({})", head[1]));
        }
        let mut len = match head[3] {
            1 => 4,
            4 => 16,
            _ => {
                let mut n = [0];
                s.read_exact(&mut n).map_err(io)?;
                usize::from(n[0])
            }
        };
        len += 2;
        s.read_exact(&mut vec![0; len]).map_err(io)?;
    } else {
        write!(s, "CONNECT {host}:{port} HTTP/1.1\r\nHost: {host}:{port}\r\n\r\n").map_err(io)?;
        let mut answer = Vec::new();
        let mut b = [0];
        while !answer.ends_with(b"\r\n\r\n") {
            if s.read(&mut b).map_err(io)? == 0 || answer.len() > 8192 {
                return Err("proxy: no answer".into());
            }
            answer.push(b[0]);
        }
        if !answer.starts_with(b"HTTP/1.1 200") && !answer.starts_with(b"HTTP/1.0 200") {
            return Err(format!("proxy: {}", String::from_utf8_lossy(&answer).lines().next().unwrap_or_default()));
        }
    }
    Ok(s)
}

impl Socket {
    /// `url`: ws:// or wss://.
    pub fn open(url: &str) -> Result<Self, String> {
        let tls = url.starts_with("wss://");
        let rest = url.split_once("://").map_or(url, |(_, r)| r);
        let authority = rest.split(['/', '?']).next().unwrap_or(rest);
        let (host, port) = match authority.rsplit_once(':') {
            Some((h, p)) => (h, p.parse().map_err(|_| "bad port")?),
            None => (authority, if tls { 443 } else { 80 }),
        };
        let stream = route(host, port, tls)?;
        stream.set_nodelay(true).ok();
        stream.set_read_timeout(Some(CONNECT)).ok();
        stream.set_write_timeout(Some(CONNECT)).ok();
        // ring rather than aws-lc: it needs no C toolchain to build. ureq uses it too.
        #[allow(deprecated)]
        let connector = tls.then(|| {
            let roots = rustls::RootCertStore { roots: webpki_roots::TLS_SERVER_ROOTS.to_vec() };
            let config = rustls::ClientConfig::builder_with_provider(Arc::new(rustls::crypto::ring::default_provider()))
                .with_safe_default_protocol_versions()
                .map_err(|e| e.to_string())?
                .with_root_certificates(roots)
                .with_no_client_auth();
            Ok::<_, String>(tungstenite::Connector::Rustls(Arc::new(config)))
        });
        let connector = connector.transpose()?.unwrap_or(tungstenite::Connector::Plain);
        let (ws, _) = tungstenite::client_tls_with_config(url, stream, None, Some(connector)).map_err(|e| match e {
            tungstenite::HandshakeError::Failure(tungstenite::Error::Http(r)) => format!("HTTP {}", r.status().as_u16()),
            tungstenite::HandshakeError::Failure(e) => e.to_string(),
            tungstenite::HandshakeError::Interrupted(_) => "no answer".into(),
        })?;
        let me = Self(ws);
        // From here on reads only look whether something came.
        me.tcp().set_read_timeout(Some(Duration::from_millis(10))).ok();
        Ok(me)
    }

    fn tcp(&self) -> &TcpStream {
        match self.0.get_ref() {
            MaybeTlsStream::Rustls(s) => &s.sock,
            MaybeTlsStream::Plain(s) => s,
            _ => unreachable!("only these two are built"),
        }
    }

    pub fn send(&mut self, text: String) -> Result<(), String> {
        self.0.send(Message::text(text)).map_err(|e| e.to_string())
    }

    /// Waits at most 10 ms.
    pub fn read(&mut self) -> Got {
        match self.0.read() {
            Ok(Message::Text(t)) => Got::Text(t.as_str().into()),
            Ok(Message::Binary(b)) => Got::Text(String::from_utf8_lossy(&b).into_owned()),
            Ok(Message::Close(c)) => Got::Closed(c.map_or_else(|| "closed".into(), |c| format!("closed {} {}", u16::from(c.code), c.reason))),
            Ok(_) => Got::Nothing,
            Err(tungstenite::Error::Io(e)) if matches!(e.kind(), std::io::ErrorKind::WouldBlock | std::io::ErrorKind::TimedOut) => Got::Nothing,
            Err(e) => Got::Closed(e.to_string()),
        }
    }

    pub fn close(mut self) {
        let _ = self.0.close(None);
        let _ = self.0.flush();
    }
}
