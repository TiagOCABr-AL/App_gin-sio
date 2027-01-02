//! Ficheiros do site (pasta `static/`): guardados em memória, comprimidos uma só vez, e com ETag para o browser
//! só os descarregar quando mudam.

use std::collections::HashMap;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::SystemTime;

use bytes::Bytes;
use flate2::{Compression, write::GzEncoder};
use sha2::{Digest, Sha256};

const PUBLICOS: [&str; 9] = [
    "/entrar.html", "/estilo.css", "/icone.svg", "/icone-180.png", "/icone-192.png", "/icone-512.png",
    "/manifest.webmanifest", "/sw.js", "/favicon.ico",
];

pub fn publico(caminho: &str) -> bool {
    PUBLICOS.contains(&caminho) || caminho.starts_with("/fonts/")
}

pub struct Ficheiro {
    pub corpo: Bytes,
    pub gzip: Option<Bytes>,
    pub tipo: &'static str,
    pub etag: String,
    pub cache: &'static str,
    mudado: SystemTime,
    tamanho: u64,
}

pub struct Estaticos {
    raiz: PathBuf,
    guardados: Mutex<HashMap<String, Arc<Ficheiro>>>,
}

pub fn gzip(dados: &[u8], nivel: Compression) -> Option<Bytes> {
    let mut g = GzEncoder::new(Vec::with_capacity(dados.len() / 3), nivel);
    g.write_all(dados).ok()?;
    g.finish().ok().map(Bytes::from)
}

fn tipo(nome: &str) -> &'static str {
    match Path::new(nome).extension().and_then(|e| e.to_str()).unwrap_or("") {
        "html" => "text/html; charset=utf-8",
        "css" => "text/css; charset=utf-8",
        "js" => "text/javascript; charset=utf-8",
        "json" => "application/json; charset=utf-8",
        "webmanifest" => "application/manifest+json; charset=utf-8",
        "svg" => "image/svg+xml",
        "png" => "image/png",
        "ico" => "image/x-icon",
        "woff2" => "font/woff2",
        "txt" => "text/plain; charset=utf-8",
        _ => "application/octet-stream",
    }
}

impl Estaticos {
    pub fn novo(raiz: PathBuf) -> Self {
        Estaticos { raiz, guardados: Mutex::default() }
    }

    /// O ficheiro de um caminho do site. Se mudou no disco (depois de um `git pull`), volta a lê-lo.
    pub fn ler(&self, caminho: &str) -> Option<Arc<Ficheiro>> {
        let nome = if caminho == "/" || caminho.is_empty() { "index.html" } else { caminho.trim_start_matches('/') };
        // Só nomes simples: nada de "..", ficheiros escondidos ou caminhos absolutos.
        let seguro = nome.split('/').all(|p| {
            !p.is_empty() && !p.starts_with('.') && p.bytes().all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b))
        });
        if !seguro {
            return None;
        }
        let alvo = self.raiz.join(nome);
        let meta = std::fs::metadata(&alvo).ok().filter(|m| m.is_file())?;
        let mudado = meta.modified().unwrap_or(SystemTime::UNIX_EPOCH);
        let mut g = self.guardados.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(f) = g.get(nome).filter(|f| f.mudado == mudado && f.tamanho == meta.len()) {
            return Some(f.clone());
        }
        let corpo = Bytes::from(std::fs::read(&alvo).ok()?);
        let tipo = tipo(nome);
        let comprimir = tipo.starts_with("text/") || tipo.contains("json") || tipo.contains("svg");
        let etag: String = Sha256::digest(&corpo)[..10].iter().map(|b| format!("{b:02x}")).collect();
        let f = Arc::new(Ficheiro {
            gzip: comprimir.then(|| gzip(&corpo, Compression::best())).flatten().filter(|z| z.len() < corpo.len()),
            tipo,
            etag: format!("\"{etag}\""),
            // As letras nunca mudam; o resto é sempre confirmado com o servidor (resposta 304, sem corpo).
            cache: if nome.starts_with("fonts/") { "public, max-age=31536000, immutable" } else { "no-cache" },
            mudado,
            tamanho: meta.len(),
            corpo,
        });
        g.insert(nome.to_owned(), f.clone());
        Some(f)
    }
}
