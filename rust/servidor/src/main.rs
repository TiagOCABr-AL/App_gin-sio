//! Servidor de casa da BIGorna, em Rust.
//!
//! Faz o mesmo que o `server.py` (mesma base de dados, mesmas rotas, mesmas mensagens) e acrescenta o que torna a
//! sincronização mais rápida: ligações que ficam abertas entre pedidos, eventos que já trazem os dados, respostas
//! comprimidas e ficheiros do site guardados pelo browser.
//!
//! Variáveis de ambiente (as mesmas):
//!   TREINOS_PORTA   porta onde escuta (por omissão 8080)
//!   TREINOS_DADOS   pasta da base de dados (por omissão ./dados)
//!   TREINOS_SITE    pasta dos ficheiros do site (por omissão ./static)
//!   TREINOS_PING    segundos entre pings no canal de eventos (por omissão 25)
//!   TREINOS_LOG     1 = escrever todos os pedidos no registo (por omissão só os que falham)

mod bd;
mod canal;
mod contas;
mod dados;
mod estaticos;
mod http;
mod partilha;

use std::net::SocketAddr;
use std::path::PathBuf;
use std::process::ExitCode;
use std::sync::Arc;
use std::sync::atomic::Ordering;
use std::time::Duration;

use hyper::server::conn::http1;
use hyper::service::service_fn;
use hyper_util::rt::{TokioIo, TokioTimer};
use socket2::{Domain, Protocol, SockRef, Socket, TcpKeepalive, Type};
use tokio::net::{TcpListener, TcpStream};
use tokio::signal::unix::{SignalKind, signal};

fn var(nome: &str, padrao: &str) -> String {
    std::env::var(nome).ok().filter(|v| !v.is_empty()).unwrap_or_else(|| padrao.to_owned())
}

fn main() -> ExitCode {
    let pasta = PathBuf::from(var("TREINOS_DADOS", "dados"));
    match std::env::args().nth(1).as_deref() {
        Some("--versao") => {
            println!("{}", env!("CARGO_PKG_VERSION"));
            return ExitCode::SUCCESS;
        }
        Some("--verificar") => {
            return match bd::verificar(&pasta) {
                Ok(m) => {
                    println!("bigorna-servidor {}: {m}", env!("CARGO_PKG_VERSION"));
                    ExitCode::SUCCESS
                }
                Err(e) => {
                    eprintln!("{e}");
                    ExitCode::FAILURE
                }
            };
        }
        Some(x) => {
            eprintln!("Opção desconhecida: {x}. Opções: --versao, --verificar");
            return ExitCode::FAILURE;
        }
        None => {}
    }
    let rt = tokio::runtime::Builder::new_multi_thread().worker_threads(2).max_blocking_threads(16).enable_all().build();
    match rt.map_err(|e| e.to_string()).and_then(|rt| {
        let r = rt.block_on(correr(pasta));
        rt.shutdown_timeout(Duration::from_secs(1));
        r
    }) {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("Não consegui arrancar: {e}");
            ExitCode::FAILURE
        }
    }
}

/// Só IPv4, como sempre foi: em IPv6 o portátil podia ficar visível fora de casa, conforme o router.
fn escutar(porta: u16) -> std::io::Result<TcpListener> {
    let s = Socket::new(Domain::IPV4, Type::STREAM, Some(Protocol::TCP))?;
    s.set_reuse_address(true)?;
    s.set_nonblocking(true)?;
    s.bind(&SocketAddr::from(([0, 0, 0, 0], porta)).into())?;
    s.listen(256)?;
    TcpListener::from_std(s.into())
}

/// Sem espera do Nagle (cada evento segue logo) e com deteção rápida de telemóveis que desapareceram da rede.
fn afinar(s: &TcpStream) {
    let _ = s.set_nodelay(true);
    let r = SockRef::from(s);
    let _ = r.set_tcp_keepalive(&TcpKeepalive::new().with_time(Duration::from_secs(60)).with_interval(Duration::from_secs(15)));
    let _ = r.set_tcp_user_timeout(Some(Duration::from_secs(60)));
}

async fn correr(pasta: PathBuf) -> Result<(), String> {
    let porta: u16 = var("TREINOS_PORTA", "8080").parse().map_err(|_| "TREINOS_PORTA inválida")?;
    let ping: f64 = var("TREINOS_PING", "25").parse().map_err(|_| "TREINOS_PING inválido")?;
    let bd = bd::Bd::abrir(&pasta)?;
    let n = contas::num_contas(&bd.leitura()).map_err(|e| e.to_string())?;
    let app = Arc::new(http::App {
        bd,
        canal: canal::Canal::default(),
        estaticos: estaticos::Estaticos::novo(PathBuf::from(var("TREINOS_SITE", "static"))),
        tentativas: contas::Tentativas::default(),
        ping: Duration::from_secs_f64(ping.clamp(0.05, 3600.0)),
        registar_tudo: var("TREINOS_LOG", "") == "1",
        sujo: false.into(),
    });
    let escuta = escutar(porta).map_err(|e| format!("porta {porta}: {e}"))?;
    let porta = escuta.local_addr().map_or(porta, |a| a.port());
    println!("BIGorna (Rust {}) a correr na porta {porta}. Dados em {}. Contas: {n}", env!("CARGO_PKG_VERSION"), pasta.join("treinos.db").display());
    if n == 0 {
        println!("Ainda não há contas: a primeira conta criada fica com os dados que já existem.");
    }

    // Depois de 20 s a funcionar, este arranque conta como bom (ver `escolher_servidor` no server.py).
    let marca = pasta.join("arranques-rust.json");
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_secs(20)).await;
        let _ = std::fs::remove_file(marca);
    });
    let a = app.clone();
    tokio::spawn(async move {
        loop {
            tokio::time::sleep(Duration::from_secs(30)).await;
            if a.sujo.swap(false, Ordering::Relaxed) {
                let a = a.clone();
                let _ = tokio::task::spawn_blocking(move || a.bd.arrumar()).await;
            }
        }
    });

    let mut terminar = signal(SignalKind::terminate()).map_err(|e| e.to_string())?;
    let mut interromper = signal(SignalKind::interrupt()).map_err(|e| e.to_string())?;
    loop {
        tokio::select! {
            r = escuta.accept() => match r {
                Ok((s, de)) => {
                    afinar(&s);
                    let app = app.clone();
                    tokio::spawn(async move {
                        let servico = service_fn(move |r| http::atender(app.clone(), r, de));
                        // Uma ligação sem pedidos durante 2 minutos é fechada.
                        let _ = http1::Builder::new()
                            .timer(TokioTimer::new())
                            .header_read_timeout(Duration::from_secs(120))
                            .serve_connection(TokioIo::new(s), servico)
                            .await;
                    });
                }
                Err(e) => {
                    eprintln!("Erro a aceitar uma ligação: {e}");
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
            },
            _ = terminar.recv() => break,
            _ = interromper.recv() => break,
        }
    }
    drop(escuta);
    app.canal.fechar();
    // Dá um instante aos pedidos a meio; cada gravação é uma transação, por isso nada fica a metade.
    tokio::time::sleep(Duration::from_millis(200)).await;
    app.bd.arrumar();
    Ok(())
}
