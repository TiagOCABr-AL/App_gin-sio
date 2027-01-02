//! Pedidos HTTP: encaminhamento e respostas. As rotas, os códigos e as mensagens são os do `server.py`.

use std::convert::Infallible;
use std::future::Future;
use std::net::SocketAddr;
use std::pin::Pin;
use std::sync::Arc;
use std::task::{Context, Poll};
use std::time::Duration;

use bytes::Bytes;
use flate2::Compression;
use http_body_util::{BodyExt, Either, Full, Limited};
use hyper::body::{Body, Frame, Incoming};
use hyper::header::{self, HeaderMap, HeaderName, HeaderValue};
use hyper::{Method, Request, Response, StatusCode};
use serde_json::{Value, json};
use tokio::time::{Instant, Sleep};

use crate::bd::{Bd, COLECOES, SESSAO_DIAS, agora};
use crate::canal::{Canal, Inscricao, evento_com_dados, evento_simples};
use crate::contas::{self, Conta, MAX_FALHAS_IP, MAX_FALHAS_NOME, Sessao, Tentativas};
use crate::dados::{self, Gravacao, id_valido};
use crate::estaticos::{Estaticos, gzip, publico};
use crate::partilha;

const MAX_CORPO: u64 = 25 * 1024 * 1024;
const BISCOITO: &str = "bigorna";
const JSON: &str = "application/json; charset=utf-8";

pub struct App {
    pub bd: Bd,
    pub canal: Canal,
    pub estaticos: Estaticos,
    pub tentativas: Tentativas,
    pub ping: Duration,
    pub registar_tudo: bool,
    /// Houve escritas desde a última arrumação do diário da base de dados.
    pub sujo: std::sync::atomic::AtomicBool,
}

type Corpo = Either<Full<Bytes>, Eventos>;
type Resposta = Response<Corpo>;

/// Resposta antes de virar HTTP (construída fora do ciclo assíncrono, junto com o trabalho da base de dados).
struct R {
    codigo: u16,
    corpo: String,
    extra: Vec<(HeaderName, String)>,
}

impl R {
    fn texto(codigo: u16, corpo: String) -> R {
        R { codigo, corpo, extra: Vec::new() }
    }
    fn json(v: Value) -> R {
        R::texto(200, v.to_string())
    }
    fn ok() -> R {
        R::texto(200, "{\"ok\":true}".into())
    }
    fn erro(codigo: u16, msg: impl AsRef<str>) -> R {
        R::texto(codigo, json!({ "erro": msg.as_ref() }).to_string())
    }
    fn com(mut self, nome: HeaderName, valor: String) -> R {
        self.extra.push((nome, valor));
        self
    }
    fn nao_encontrado() -> R {
        R::erro(404, "Não encontrado")
    }
    fn expirada() -> R {
        R::erro(401, "Sessão expirada")
    }
}

impl From<rusqlite::Error> for R {
    fn from(e: rusqlite::Error) -> R {
        eprintln!("Erro na base de dados: {e}");
        R::erro(500, "Erro no servidor")
    }
}

/// O que interessa de um pedido, já sem o corpo.
struct Pedido {
    metodo: Method,
    caminho: String,
    pergunta: String,
    ip: String,
    https: bool,
    token: Option<String>,
    agente: String,
    json: bool,
    gzip: bool,
    etag: Option<String>,
    tamanho: Option<u64>,
    dispositivo: Option<String>,
}

fn cabecalho<'a>(h: &'a HeaderMap, nome: &str) -> &'a str {
    h.get(nome).and_then(|v| v.to_str().ok()).unwrap_or("")
}

impl Pedido {
    fn ler(r: &Request<Incoming>, de: SocketAddr) -> Pedido {
        let h = r.headers();
        // Atrás do Tailscale (serve/funnel) os pedidos chegam de 127.0.0.1; o endereço real vem no cabeçalho.
        let por_fora = cabecalho(h, "x-forwarded-for");
        let ip = if de.ip().to_canonical().is_loopback() && !por_fora.is_empty() {
            por_fora.rsplit(',').next().unwrap_or("").trim().chars().take(64).collect()
        } else {
            de.ip().to_canonical().to_string()
        };
        // App Android: "Authorization: Bearer <token>"; app web: cookie.
        let auth = cabecalho(h, "authorization");
        let token = if auth.get(..7).is_some_and(|p| p.eq_ignore_ascii_case("bearer ")) {
            Some(auth[7..].trim())
        } else {
            h.get_all(header::COOKIE)
                .iter()
                .filter_map(|v| v.to_str().ok())
                .flat_map(|v| v.split(';'))
                .filter_map(|p| p.trim().split_once('='))
                .find(|(k, _)| *k == BISCOITO)
                .map(|(_, v)| v.trim_matches('"'))
        };
        Pedido {
            metodo: r.method().clone(),
            caminho: r.uri().path().to_owned(),
            pergunta: r.uri().query().unwrap_or("").to_owned(),
            ip,
            https: cabecalho(h, "x-forwarded-proto").eq_ignore_ascii_case("https"),
            token: token.filter(|t| !t.is_empty()).map(str::to_owned),
            agente: cabecalho(h, "user-agent").to_owned(),
            json: cabecalho(h, "content-type").starts_with("application/json"),
            gzip: cabecalho(h, "accept-encoding").contains("gzip"),
            etag: h.get(header::IF_NONE_MATCH).and_then(|v| v.to_str().ok()).map(str::to_owned),
            tamanho: cabecalho(h, "content-length").parse().ok(),
            dispositivo: Some(cabecalho(h, "x-dispositivo")).filter(|d| id_valido(d)).map(str::to_owned),
        }
    }

    fn param(&self, nome: &str) -> Option<&str> {
        self.pergunta.split('&').filter_map(|p| p.split_once('=')).find(|(k, _)| *k == nome).map(|(_, v)| v)
    }

    fn biscoito(&self, token: &str, max_age: i64) -> String {
        let seguro = if self.https { "; Secure" } else { "" };
        format!("{BISCOITO}={token}; Path=/; Max-Age={max_age}; HttpOnly; SameSite=Lax{seguro}")
    }
}

// =====================================================================================================
// Entrada
// =====================================================================================================

pub async fn atender(app: Arc<App>, r: Request<Incoming>, de: SocketAddr) -> Result<Resposta, Infallible> {
    let p = Pedido::ler(&r, de);
    let linha = format!("{} {} {}", p.ip, p.metodo, p.caminho);
    let sem_corpo = p.metodo == Method::HEAD;
    let mut resposta = encaminhar(app.clone(), p, r).await;
    let codigo = resposta.status().as_u16();
    if app.registar_tudo || (codigo >= 400 && codigo != 401) {
        eprintln!("{linha} {codigo}");
    }
    let h = resposta.headers_mut();
    h.insert("x-content-type-options", HeaderValue::from_static("nosniff"));
    h.insert("x-frame-options", HeaderValue::from_static("DENY"));
    h.insert("referrer-policy", HeaderValue::from_static("same-origin"));
    if sem_corpo {
        *resposta.body_mut() = Either::Left(Full::default());
    }
    Ok(resposta)
}

async fn encaminhar(app: Arc<App>, p: Pedido, r: Request<Incoming>) -> Resposta {
    let leitura = matches!(p.metodo, Method::GET | Method::HEAD);
    if leitura && p.caminho != "/api" && !p.caminho.starts_with("/api/") {
        return bloqueante(move || estatico(&app, &p)).await;
    }
    if leitura && p.caminho == "/api/eventos" {
        return bloqueante(move || eventos(app, &p)).await;
    }
    let corpo = if leitura || p.metodo == Method::DELETE {
        None
    } else {
        if p.tamanho.is_some_and(|n| n > MAX_CORPO) {
            let (codigo, msg) = if p.caminho == "/api/sync" { (413, "Pedido demasiado grande") } else { (400, "Pedido inválido") };
            return montar(R::erro(codigo, msg).com(header::CONNECTION, "close".into()), false);
        }
        match Limited::new(r.into_body(), MAX_CORPO as usize).collect().await {
            Ok(c) => Some(c.to_bytes()),
            Err(_) => return montar(R::erro(400, "Pedido inválido").com(header::CONNECTION, "close".into()), false),
        }
    };
    bloqueante(move || {
        let comprimir = p.gzip;
        let r = api(&app, &p, corpo).unwrap_or_else(|r| r);
        montar(r, comprimir)
    })
    .await
}

/// Base de dados, palavras-passe e compressão correm fora do ciclo assíncrono.
async fn bloqueante(f: impl FnOnce() -> Resposta + Send + 'static) -> Resposta {
    tokio::task::spawn_blocking(f).await.unwrap_or_else(|_| montar(R::erro(500, "Erro no servidor"), false))
}

fn montar(r: R, comprimir: bool) -> Resposta {
    let mut b = Response::builder().status(r.codigo).header(header::CONTENT_TYPE, JSON).header(header::CACHE_CONTROL, "no-store");
    let mut corpo = Bytes::from(r.corpo);
    // Abaixo de 1 KB a resposta já cabe num só pacote: comprimir não ganha nada.
    if comprimir && corpo.len() > 1024 {
        if let Some(z) = gzip(&corpo, Compression::fast()) {
            corpo = z;
            b = b.header(header::CONTENT_ENCODING, "gzip");
        }
        b = b.header(header::VARY, "Accept-Encoding");
    }
    for (k, v) in r.extra {
        b = b.header(k, v);
    }
    b.body(Either::Left(Full::new(corpo))).expect("resposta")
}

// =====================================================================================================
// Site
// =====================================================================================================

fn estatico(app: &App, p: &Pedido) -> Resposta {
    if !publico(&p.caminho) && !matches!(utilizador(app, p), Ok(Some(_))) {
        return Response::builder()
            .status(StatusCode::FOUND)
            .header(header::LOCATION, "/entrar.html")
            .header(header::CACHE_CONTROL, "no-store")
            .body(Either::Left(Full::default()))
            .expect("resposta");
    }
    let Some(f) = app.estaticos.ler(&p.caminho) else { return montar(R::nao_encontrado(), false) };
    let b = Response::builder()
        .header(header::ETAG, &f.etag)
        .header(header::CACHE_CONTROL, f.cache)
        .header(header::VARY, "Accept-Encoding");
    if p.etag.as_deref().is_some_and(|e| e.split(',').any(|x| x.trim().trim_start_matches("W/") == f.etag)) {
        return b.status(StatusCode::NOT_MODIFIED).body(Either::Left(Full::default())).expect("resposta");
    }
    let b = b.header(header::CONTENT_TYPE, f.tipo);
    match &f.gzip {
        Some(z) if p.gzip => b.header(header::CONTENT_ENCODING, "gzip").body(Either::Left(Full::new(z.clone()))),
        _ => b.body(Either::Left(Full::new(f.corpo.clone()))),
    }
    .expect("resposta")
}

// =====================================================================================================
// Sessão
// =====================================================================================================

/// (uid, hash da sessão) ou None.
fn utilizador(app: &App, p: &Pedido) -> Result<Option<(i64, String)>, R> {
    let Some(token) = &p.token else { return Ok(None) };
    let s = contas::sessao(&app.bd.leitura(), token)?;
    Ok(match s {
        Sessao::Nenhuma => None,
        Sessao::Expirada(th) => {
            app.bd.escrita().execute("DELETE FROM sessoes WHERE token=?", [th])?;
            None
        }
        Sessao::Ativa(uid, th, atualizar) => {
            if atualizar {
                app.bd.escrita().execute("UPDATE sessoes SET visto=? WHERE token=?", rusqlite::params![agora(), th])?;
            }
            Some((uid, th))
        }
    })
}

fn autenticar(app: &App, p: &Pedido) -> Result<(Conta, String), R> {
    let (uid, th) = utilizador(app, p)?.ok_or_else(R::expirada)?;
    let c = contas::conta(&app.bd.leitura(), uid)?.ok_or_else(R::expirada)?;
    Ok((c, th))
}

fn rever_canais(app: &App, uid: i64) {
    let con = app.bd.leitura();
    app.canal.rever(uid, |th| contas::sessao_ativa(&con, th, uid));
}

/// Grava numa transação e avisa logo os outros dispositivos, ainda com a vez de escrever na mão (os avisos saem
/// pela ordem das gravações).
fn gravar(app: &App, p: &Pedido, uid: i64, f: impl FnOnce(&mut Gravacao) -> Result<(), R>) -> Result<R, R> {
    let mut con = app.bd.escrita();
    let mut g = Gravacao::nova(&mut con, uid)?;
    f(&mut g)?;
    let seq = g.seq();
    if let Some(a) = g.terminar(p.dispositivo.clone())? {
        app.canal.avisar(uid, &a);
        app.sujo.store(true, std::sync::atomic::Ordering::Relaxed);
    }
    Ok(R::texto(200, format!("{{\"ok\":true,\"seq\":{seq}}}")))
}

// =====================================================================================================
// API
// =====================================================================================================

fn ler_json(p: &Pedido, corpo: Option<Bytes>) -> Option<Value> {
    // Exigir JSON obriga o navegador a pedir licença antes de um pedido vindo de outro site.
    if !p.json {
        return None;
    }
    match corpo {
        Some(b) if !b.is_empty() => serde_json::from_slice(&b).ok(),
        _ => Some(Value::Null),
    }
}

fn api(app: &App, p: &Pedido, corpo: Option<Bytes>) -> Result<R, R> {
    let partes: Vec<&str> = p.caminho.split('/').filter(|x| !x.is_empty()).skip(1).collect();
    match p.metodo {
        Method::GET | Method::HEAD => ler(app, p, &partes),
        Method::POST => enviar(app, p, &partes, corpo),
        Method::PUT => {
            let (eu, _) = autenticar(app, p)?;
            let corpo = ler_json(p, corpo).ok_or_else(|| R::erro(400, "JSON inválido"))?;
            substituir(app, p, &partes, eu, corpo)
        }
        Method::DELETE => remover(app, p, &partes),
        _ => Err(R::erro(501, "Método não suportado")),
    }
}

fn ler(app: &App, p: &Pedido, partes: &[&str]) -> Result<R, R> {
    match partes {
        ["saude"] => {
            let mut o = json!({"ok": true, "servidor": "rust", "versao": env!("CARGO_PKG_VERSION")});
            if app.registar_tudo {
                o["canais"] = app.canal.abertas().into();
            }
            return Ok(R::json(o));
        }
        ["registo"] => {
            let con = app.bd.leitura();
            return Ok(R::json(json!({"abertos": contas::registos_abertos(&con)?, "primeira": contas::num_contas(&con)? == 0})));
        }
        _ => {}
    }
    let (eu, _) = autenticar(app, p)?;
    match partes {
        ["conta"] => {
            let mut o = json!({"id": eu.id, "nome": eu.nome, "admin": eu.admin, "criado": eu.criado, "perfil": eu.perfil, "partilha": eu.partilha});
            if eu.admin {
                o["registos_abertos"] = contas::registos_abertos(&app.bd.leitura())?.into();
            }
            Ok(R::json(o))
        }
        ["partilhados"] => {
            let invalido = || R::erro(400, "Pedido inválido");
            let antes: f64 = p.param("antes").map_or(Ok(f64::INFINITY), str::parse).map_err(|_| invalido())?;
            let quantos: i64 = p.param("n").map_or(Ok(30), str::parse).map_err(|_| invalido())?;
            if antes.is_nan() {
                return Err(invalido());
            }
            Ok(R::json(partilha::partilhados(&mut app.bd.leitura(), eu.id, antes, quantos.clamp(1, 100))?))
        }
        ["dados"] => {
            let mut s = dados::tudo(&mut app.bd.leitura(), eu.id)?;
            s.push('}');
            Ok(R::texto(200, s))
        }
        ["exportar"] => {
            let mut s = dados::tudo(&mut app.bd.leitura(), eu.id)?;
            let data = jiff::Zoned::now();
            s.push_str(&format!(
                ",\"formato\":\"treinos-v1\",\"conta\":{},\"exportado\":\"{}\"}}",
                Value::from(eu.nome),
                data.strftime("%Y-%m-%d %H:%M")
            ));
            let v: Value = serde_json::from_str(&s).map_err(|_| R::erro(500, "Erro no servidor"))?;
            let mut out = Vec::new();
            let mut ser = serde_json::Serializer::with_formatter(&mut out, serde_json::ser::PrettyFormatter::with_indent(b" "));
            serde::Serialize::serialize(&v, &mut ser).expect("json");
            let nome = format!("bigorna-copia-{}.json", data.strftime("%Y-%m-%d"));
            Ok(R::texto(200, String::from_utf8(out).expect("utf-8"))
                .com(header::CONTENT_DISPOSITION, format!("attachment; filename=\"{nome}\"")))
        }
        _ if !eu.admin => {
            let codigo = if matches!(partes, ["copias"] | ["contas"]) { 403 } else { 404 };
            Err(R::erro(codigo, "Sem permissão"))
        }
        ["copias"] => {
            let lido = std::fs::read(app.bd.pasta.join("estado-copias.json")).ok();
            let mut o = lido.and_then(|b| serde_json::from_slice::<Value>(&b).ok()).filter(Value::is_object).unwrap_or(json!({}));
            let definida = |v: &str| std::env::var(v).is_ok_and(|x| !x.is_empty());
            o["fora_configurada"] = definida("TREINOS_COPIA_GIT").into();
            o["disco_configurado"] = definida("TREINOS_COPIA_DISCO").into();
            Ok(R::json(o))
        }
        ["contas"] => Ok(R::json(contas::lista_contas(&app.bd.leitura())?)),
        _ => Err(R::nao_encontrado()),
    }
}

fn texto_de(v: Option<&Value>) -> String {
    match v {
        None => String::new(),
        Some(Value::String(s)) => s.clone(),
        Some(v) => v.to_string(),
    }
}

const TENTATIVAS: &str = "Demasiadas tentativas. Espera 15 minutos.";

/// Confirma a palavra-passe da própria pessoa (para a mudar ou apagar a conta).
fn confirmar_senha(app: &App, eu: &Conta, senha: &str, errada: &str) -> Result<(), R> {
    let chave = format!("nome:{}", eu.nome);
    if app.tentativas.bloqueado(&[(&chave, MAX_FALHAS_NOME)]) {
        return Err(R::erro(429, TENTATIVAS));
    }
    let guardada = contas::senha_guardada(&app.bd.leitura(), eu.id)?;
    if !contas::confere(senha, guardada.as_deref()) {
        app.tentativas.falhou(&[&chave]);
        return Err(R::erro(403, errada));
    }
    Ok(())
}

fn enviar(app: &App, p: &Pedido, partes: &[&str], corpo: Option<Bytes>) -> Result<R, R> {
    let corpo = ler_json(p, corpo).ok_or_else(|| R::erro(400, "Pedido inválido"))?;
    if let ["entrar"] | ["registar"] = partes {
        if !corpo.is_object() {
            return Err(R::erro(400, "Pedido inválido"));
        }
        let nome = texto_de(corpo.get("nome")).trim().to_lowercase();
        // Com "cliente" (app Android) a resposta inclui o token, para usar em "Authorization: Bearer".
        let com_token = match corpo.get("cliente") {
            None | Some(Value::Null | Value::Bool(false)) => false,
            Some(Value::String(s)) => !s.is_empty(),
            Some(_) => true,
        };
        return if partes == ["entrar"] {
            entrar(app, p, &nome, &texto_de(corpo.get("senha")), com_token)
        } else {
            registar(app, p, &nome, corpo.get("senha").and_then(Value::as_str), com_token)
        };
    }
    let (eu, th) = autenticar(app, p)?;
    match partes {
        ["sync"] => {
            let pedido = dados::validar_sync(corpo).map_err(|e| R::erro(400, e))?;
            if pedido.mudancas.is_empty() {
                // Só receber: não ocupa a vez de escrever.
                let (s, _) = dados::so_receber(&app.bd.leitura(), eu.id, &pedido)?;
                return Ok(R::texto(200, s));
            }
            let mut con = app.bd.escrita();
            let (s, aviso) = dados::sincronizar(&mut con, eu.id, pedido, p.dispositivo.clone())?;
            if let Some(a) = aviso {
                app.canal.avisar(eu.id, &a);
                app.sujo.store(true, std::sync::atomic::Ordering::Relaxed);
            }
            Ok(R::texto(200, s))
        }
        ["sair"] => {
            app.bd.escrita().execute("DELETE FROM sessoes WHERE token=?", [&th])?;
            rever_canais(app, eu.id);
            Ok(R::ok().com(header::SET_COOKIE, p.biscoito("", 0)))
        }
        ["sair-outros"] => {
            let n = app.bd.escrita().execute("DELETE FROM sessoes WHERE uid=? AND token<>?", rusqlite::params![eu.id, th])?;
            rever_canais(app, eu.id);
            Ok(R::json(json!({"ok": true, "terminadas": n})))
        }
        ["senha"] => {
            confirmar_senha(app, &eu, &texto_de(corpo.get("atual")), "A palavra-passe atual está errada.")?;
            let nova = corpo.get("nova").and_then(Value::as_str);
            contas::senha_valida(nova, &eu.nome).map_err(|e| R::erro(400, e))?;
            let hash = contas::fazer_hash(nova.unwrap_or(""));
            contas::mudar_senha(&mut app.bd.escrita(), eu.id, &hash, Some(&th))?;
            rever_canais(app, eu.id);
            Ok(R::ok())
        }
        ["apagar-conta"] => {
            if eu.admin {
                return Err(R::erro(400, "A conta principal não pode ser apagada."));
            }
            confirmar_senha(app, &eu, &texto_de(corpo.get("senha")), "Palavra-passe errada.")?;
            contas::apagar_conta(&mut app.bd.escrita(), eu.id)?;
            rever_canais(app, eu.id);
            Ok(R::ok().com(header::SET_COOKIE, p.biscoito("", 0)))
        }
        ["importar"] => {
            gravar(app, p, eu.id, |g| g.importar(&eu.nome, &corpo).map_err(|e| R::erro(400, e)))
        }
        // ----- só para a conta principal -----
        ["contas", id, "senha"] if eu.admin && numero(id) => {
            let alvo: i64 = id.parse().unwrap_or(0);
            if alvo == eu.id || contas::conta(&app.bd.leitura(), alvo)?.is_none() {
                return Err(R::erro(404, "Conta não encontrada"));
            }
            let temporaria = contas::senha_temporaria();
            contas::mudar_senha(&mut app.bd.escrita(), alvo, &contas::fazer_hash(&temporaria), None)?;
            rever_canais(app, alvo);
            Ok(R::json(json!({"ok": true, "senha": temporaria})))
        }
        _ => Err(R::nao_encontrado()),
    }
}

fn numero(t: &str) -> bool {
    !t.is_empty() && t.bytes().all(|b| b.is_ascii_digit())
}

fn com_sessao(p: &Pedido, mut o: Value, token: String, com_token: bool) -> R {
    let biscoito = p.biscoito(&token, SESSAO_DIAS * 86400);
    if com_token {
        o["token"] = token.into();
    }
    R::json(o).com(header::SET_COOKIE, biscoito)
}

fn entrar(app: &App, p: &Pedido, nome: &str, senha: &str, com_token: bool) -> Result<R, R> {
    let (chave, ip) = (format!("nome:{nome}"), format!("ip:{}", p.ip));
    if app.tentativas.bloqueado(&[(&chave, MAX_FALHAS_NOME), (&ip, MAX_FALHAS_IP)]) {
        return Err(R::erro(429, "Demasiadas tentativas erradas. Espera 15 minutos e tenta outra vez."));
    }
    let linha: Option<(i64, String)> = {
        use rusqlite::OptionalExtension;
        let con = app.bd.leitura();
        con.query_row("SELECT id, senha FROM utilizadores WHERE nome=?", [nome], |r| Ok((r.get(0)?, r.get(1)?))).optional()?
    };
    let certa = contas::confere(senha, linha.as_ref().map(|l| l.1.as_str()));
    let Some((uid, _)) = linha.filter(|_| certa) else {
        app.tentativas.falhou(&[&chave, &ip]);
        return Err(R::erro(403, "Nome de utilizador ou palavra-passe errados."));
    };
    app.tentativas.limpar(&chave);
    let token = contas::nova_sessao(&app.bd.escrita(), uid, &p.agente)?;
    Ok(com_sessao(p, json!({"ok": true}), token, com_token))
}

fn registar(app: &App, p: &Pedido, nome: &str, senha: Option<&str>, com_token: bool) -> Result<R, R> {
    {
        let con = app.bd.leitura();
        if contas::num_contas(&con)? != 0 && !contas::registos_abertos(&con)? {
            return Err(R::erro(403, "A criação de contas novas está fechada. Pede a quem gere a BIGorna para a abrir."));
        }
    }
    let chave = format!("registo:{}", p.ip);
    if app.tentativas.contas_a_mais(&chave) {
        return Err(R::erro(429, "Foram criadas demasiadas contas a partir daqui. Tenta mais tarde."));
    }
    if !contas::nome_valido(nome) {
        return Err(R::erro(400, "O nome de utilizador deve ter 3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _."));
    }
    contas::senha_valida(senha, nome).map_err(|e| R::erro(400, e))?;
    let hash = contas::fazer_hash(senha.unwrap_or(""));
    let Some((uid, primeira)) = contas::criar_conta(&mut app.bd.escrita(), nome, &hash)? else {
        return Err(R::erro(409, "Esse nome de utilizador já existe. Escolhe outro."));
    };
    app.tentativas.falhou(&[&chave]); // conta para o limite de contas por hora
    let token = contas::nova_sessao(&app.bd.escrita(), uid, &p.agente)?;
    Ok(com_sessao(p, json!({"ok": true, "primeira": primeira}), token, com_token))
}

fn colecao(nome: &str) -> Option<&'static str> {
    COLECOES.into_iter().find(|c| *c == nome)
}

fn substituir(app: &App, p: &Pedido, partes: &[&str], eu: Conta, corpo: Value) -> Result<R, R> {
    match partes {
        ["ativo"] => {
            let doc = match corpo {
                Value::Null => None,
                Value::Object(o) => Some(o),
                _ => return Err(R::erro(400, "Formato inválido")),
            };
            gravar(app, p, eu.id, |g| Ok(g.gravar_ativo(doc.as_ref())?))
        }
        ["perfil"] => {
            let perfil = contas::limpar_perfil(&corpo).ok_or_else(|| R::erro(400, "Perfil inválido"))?;
            app.bd.escrita().execute("UPDATE utilizadores SET perfil=? WHERE id=?", rusqlite::params![perfil.to_string(), eu.id])?;
            Ok(R::json(json!({"ok": true, "perfil": perfil})))
        }
        ["partilha"] => {
            let ligada = corpo.get("ligada").and_then(Value::as_bool).ok_or_else(|| R::erro(400, "Formato inválido"))?;
            partilha::mudar(&app.bd.escrita(), eu.id, ligada)?;
            Ok(R::json(json!({"ok": true, "partilha": ligada})))
        }
        ["registos"] if eu.admin => {
            let abertos = matches!(corpo.get("abertos"), Some(Value::Bool(true)));
            app.bd.escrita().execute("INSERT OR REPLACE INTO estado VALUES ('registos', ?)", [if abertos { "1" } else { "0" }])?;
            Ok(R::json(json!({"ok": true, "abertos": abertos})))
        }
        [c, id] if id_valido(id) => {
            let c = colecao(c).ok_or_else(R::nao_encontrado)?;
            let Value::Object(doc) = corpo else { return Err(R::erro(400, "Formato inválido")) };
            gravar(app, p, eu.id, |g| Ok(g.gravar(c, id, doc)?))
        }
        _ => Err(R::nao_encontrado()),
    }
}

fn remover(app: &App, p: &Pedido, partes: &[&str]) -> Result<R, R> {
    let (eu, _) = autenticar(app, p)?;
    match partes {
        ["ativo"] => return gravar(app, p, eu.id, |g| Ok(g.gravar_ativo(None)?)),
        ["contas", id] if eu.admin && numero(id) => {
            let alvo: i64 = id.parse().unwrap_or(0);
            if alvo == eu.id || contas::conta(&app.bd.leitura(), alvo)?.is_none() {
                return Err(R::erro(404, "Conta não encontrada"));
            }
            contas::apagar_conta(&mut app.bd.escrita(), alvo)?;
            rever_canais(app, alvo);
        }
        [c, id] if id_valido(id) => {
            let c = colecao(c).ok_or_else(R::nao_encontrado)?;
            return gravar(app, p, eu.id, |g| Ok(g.apagar(c, id)?));
        }
        _ => return Err(R::nao_encontrado()),
    }
    Ok(R::ok())
}

// =====================================================================================================
// Canal de eventos (Server-Sent Events)
// =====================================================================================================

/// `GET /api/eventos`: o contador atual e, a seguir, cada mudança no momento em que é gravada.
///
/// Parâmetros opcionais (as apps antigas não os mandam e recebem só `{"seq": N}`):
/// - `dados=1`: os eventos trazem também os documentos (`{"seq":N,"desde":A,"mudancas":[…]}`);
/// - `desde=N`: até onde a app já tem; o primeiro evento traz o que falta;
/// - `disp=ID`: este dispositivo; do que ele próprio gravar só recebe `{"seq":N,"desde":A,"proprio":true}`.
fn eventos(app: Arc<App>, p: &Pedido) -> Resposta {
    let (eu, th) = match autenticar(&app, p) {
        Ok(x) => x,
        Err(r) => return montar(r, false),
    };
    let b = Response::builder()
        .header(header::CONTENT_TYPE, "text/event-stream")
        .header(header::CACHE_CONTROL, "no-store")
        .header("x-accel-buffering", "no");
    if p.metodo == Method::HEAD {
        return b.body(Either::Left(Full::default())).expect("resposta");
    }
    let com_dados = p.param("dados") == Some("1");
    let dispositivo = p.param("disp").filter(|d| id_valido(d)).map(str::to_owned);
    let desde: Option<i64> = p.param("desde").and_then(|d| d.parse().ok()).filter(|_| com_dados);
    // Com a vez de escrever na mão: nenhuma mudança se perde entre a leitura inicial e a inscrição.
    let con = app.bd.escrita();
    let primeiro = match dados::desde_a_ligacao(&con, eu.id, desde.unwrap_or(i64::MAX)) {
        Ok((seq, Some(m))) => evento_com_dados(desde.unwrap_or(0), seq, &m),
        Ok((seq, None)) => evento_simples(seq),
        Err(e) => return montar(e.into(), false),
    };
    let inscricao = app.canal.entrar(eu.id, &th, com_dados, dispositivo);
    drop(con);
    let Some(inscricao) = inscricao else {
        return montar(R::erro(503, "Demasiadas ligações abertas. Tenta mais tarde.").com(header::RETRY_AFTER, "30".into()), false);
    };
    let espera = Box::pin(tokio::time::sleep(app.ping));
    b.body(Either::Right(Eventos { app, inscricao, sessao: th, primeiro: Some(primeiro), espera })).expect("resposta")
}

/// Corpo da resposta de `/api/eventos`. Ao ser largado (a app fechou a ligação) sai do canal.
pub struct Eventos {
    app: Arc<App>,
    inscricao: Inscricao,
    sessao: String,
    primeiro: Option<Bytes>,
    espera: Pin<Box<Sleep>>,
}

impl Body for Eventos {
    type Data = Bytes;
    type Error = Infallible;

    fn poll_frame(mut self: Pin<&mut Self>, cx: &mut Context<'_>) -> Poll<Option<Result<Frame<Bytes>, Infallible>>> {
        let adiar = Instant::now() + self.app.ping;
        if let Some(b) = self.primeiro.take() {
            return Poll::Ready(Some(Ok(Frame::data(b))));
        }
        if let Poll::Ready(x) = self.inscricao.rx.poll_recv(cx) {
            self.espera.as_mut().reset(adiar);
            return Poll::Ready(x.map(|b| Ok(Frame::data(b))));
        }
        if self.espera.as_mut().poll(cx).is_ready() {
            self.espera.as_mut().reset(adiar);
            // Uma consulta de microssegundos, a cada 25 s.
            if !contas::sessao_ativa(&self.app.bd.leitura(), &self.sessao, self.inscricao.uid) {
                return Poll::Ready(None);
            }
            cx.waker().wake_by_ref();
            return Poll::Ready(Some(Ok(Frame::data(Bytes::from_static(b": ping\n\n")))));
        }
        Poll::Pending
    }
}

impl Drop for Eventos {
    fn drop(&mut self) {
        self.app.canal.sair(self.inscricao.uid, self.inscricao.id);
    }
}

