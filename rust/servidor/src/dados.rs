//! Documentos de cada pessoa: leitura, escrita com contador `seq`, sincronização e importação.

use std::collections::HashSet;
use std::fmt::Write;

use rusqlite::{Connection, OptionalExtension, Transaction, TransactionBehavior, params};
use serde_json::{Map, Value};

use crate::bd::{COLECOES, Res, TABELAS, agora, agora_ms, tabela};
use crate::canal::{Aviso, MAX_BYTES_EVENTO};

pub const SYNC_MAX_MUDANCAS: usize = 2000;
pub const SYNC_MAX_DEVOLVER: usize = 5000;

pub fn id_valido(id: &str) -> bool {
    (1..=64).contains(&id.len()) && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}

pub fn seq_atual(con: &Connection, uid: i64) -> Res<i64> {
    Ok(con.prepare_cached("SELECT valor FROM seqs WHERE uid=?")?.query_row([uid], |r| r.get(0)).optional()?.unwrap_or(0))
}

// ---------- formato ----------

struct Linha {
    colecao: &'static str,
    id: String,
    dados: String,
    ts: f64,
    apagado: bool,
    seq: i64,
}

/// `{"colecao":…,"id":…,"ts":…,"apagado":…,"seq":…,"dados":{…}}`. Os dados vão tal como estão guardados,
/// sem os voltar a interpretar.
fn escrever_doc(s: &mut String, l: &Linha) {
    s.push_str("{\"colecao\":\"");
    s.push_str(l.colecao);
    s.push_str("\",\"id\":");
    s.push_str(&texto_json(&l.id));
    s.push_str(",\"ts\":");
    escrever_ts(s, l.ts);
    let _ = write!(s, ",\"apagado\":{},\"seq\":{}", l.apagado, l.seq);
    if !l.apagado {
        s.push_str(",\"dados\":");
        s.push_str(&l.dados);
    }
    s.push('}');
}

fn escrever_ts(s: &mut String, ts: f64) {
    let _ = if ts.fract() == 0.0 && ts.abs() < 9e15 { write!(s, "{}", ts as i64) } else { write!(s, "{ts}") };
}

fn texto_json(t: &str) -> String {
    serde_json::to_string(t).expect("texto")
}

fn lista_docs<'a>(linhas: impl IntoIterator<Item = &'a Linha>) -> String {
    let mut s = String::from("[");
    for (i, l) in linhas.into_iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        escrever_doc(&mut s, l);
    }
    s.push(']');
    s
}

// ---------- escrita ----------

/// Uma gravação: junta o que mudou, para depois avisar os outros dispositivos.
pub struct Gravacao<'c> {
    tx: Transaction<'c>,
    uid: i64,
    antes: i64,
    seq: i64,
    gravados: Vec<Linha>,
    bytes: usize,
}

impl<'c> Gravacao<'c> {
    pub fn nova(con: &'c mut Connection, uid: i64) -> Res<Self> {
        let tx = con.transaction_with_behavior(TransactionBehavior::Immediate)?;
        let antes = seq_atual(&tx, uid)?;
        Ok(Gravacao { tx, uid, antes, seq: antes, gravados: Vec::new(), bytes: 0 })
    }

    /// O contador da conta, já com o que esta gravação mudou.
    pub fn seq(&self) -> i64 {
        self.seq
    }

    /// (ts, apagado) da versão guardada.
    fn guardado(&self, t: &str, id: &str) -> Res<Option<(f64, bool)>> {
        self.tx
            .prepare_cached(&format!("SELECT ts, apagado FROM {t} WHERE uid=? AND id=?"))?
            .query_row(params![self.uid, id], |r| Ok((r.get::<_, Option<f64>>(0)?.unwrap_or(0.0), r.get::<_, i64>(1)? != 0)))
            .optional()
    }

    /// Carimbo de uma escrita da app web: agora, mas nunca antes do que já está guardado (a web grava por ordem de
    /// chegada; um relógio adiantado noutro dispositivo não a pode esconder).
    fn ts_servidor(guardado: Option<(f64, bool)>) -> f64 {
        let agora = agora_ms() as f64;
        guardado.map_or(agora, |(ts, _)| agora.max(ts.trunc() + 1.0))
    }

    /// Verdadeiro se o treino em curso já está guardado em `treinos` (não o deixa ressuscitar).
    fn treino_terminado(&self, ativo: &Map<String, Value>) -> Res<bool> {
        let Some(id) = ativo.get("id").and_then(Value::as_str) else { return Ok(false) };
        self.tx.prepare_cached("SELECT 1 FROM treinos WHERE uid=? AND id=? AND apagado=0")?.exists(params![self.uid, id])
    }

    /// Grava um documento (ou a marca de apagado, com `dados` = None) com o `seq` seguinte da pessoa.
    fn escrever(&mut self, colecao: &'static str, id: &str, dados: Option<&Map<String, Value>>, ts: f64) -> Res<()> {
        self.seq += 1;
        let l = Linha {
            colecao,
            id: id.to_owned(),
            dados: dados.map_or_else(|| "{}".to_owned(), |d| serde_json::to_string(d).expect("json")),
            ts,
            apagado: dados.is_none(),
            seq: self.seq,
        };
        self.tx
            .prepare_cached(&format!(
                "INSERT INTO {} (uid, id, dados, atualizado, ts, apagado, seq) VALUES (?, ?, ?, ?, ?, ?, ?) \
                 ON CONFLICT(uid, id) DO UPDATE SET dados=excluded.dados, atualizado=excluded.atualizado, \
                 ts=excluded.ts, apagado=excluded.apagado, seq=excluded.seq",
                tabela(colecao).expect("coleção")
            ))?
            .execute(params![self.uid, l.id, l.dados, agora(), ts, l.apagado, l.seq])?;
        self.bytes += l.dados.len() + 120;
        if self.bytes <= MAX_BYTES_EVENTO {
            self.gravados.retain(|x| x.colecao != colecao || x.id != id);
            self.gravados.push(l);
        } else {
            self.gravados.clear();
        }
        Ok(())
    }

    /// Confirma a transação. None se nada mudou.
    pub fn terminar(self, origem: Option<String>) -> Res<Option<Aviso>> {
        if self.seq == self.antes {
            self.tx.commit()?;
            return Ok(None);
        }
        self.tx
            .prepare_cached("INSERT INTO seqs (uid, valor) VALUES (?, ?) ON CONFLICT(uid) DO UPDATE SET valor=excluded.valor")?
            .execute(params![self.uid, self.seq])?;
        let mudancas = (!self.gravados.is_empty()).then(|| lista_docs(&self.gravados));
        self.tx.commit()?;
        Ok(Some(Aviso { antes: self.antes, seq: self.seq, mudancas, origem }))
    }

    // ----- app web -----

    pub fn gravar(&mut self, colecao: &'static str, id: &str, mut doc: Map<String, Value>) -> Res<()> {
        doc.insert("id".into(), id.into());
        let ts = Self::ts_servidor(self.guardado(tabela(colecao).expect("coleção"), id)?);
        self.escrever(colecao, id, Some(&doc), ts)
    }

    pub fn apagar(&mut self, colecao: &'static str, id: &str) -> Res<()> {
        let g = self.guardado(tabela(colecao).expect("coleção"), id)?;
        if g.is_some_and(|(_, apagado)| apagado) {
            return Ok(()); // já estava apagado
        }
        self.escrever(colecao, id, None, Self::ts_servidor(g))
    }

    pub fn gravar_ativo(&mut self, doc: Option<&Map<String, Value>>) -> Res<()> {
        match doc {
            None => self.apagar("estado", "ativo"),
            // PUT atrasado de um treino que já foi terminado: ignora.
            Some(d) if self.treino_terminado(d)? => Ok(()),
            Some(d) => {
                let ts = Self::ts_servidor(self.guardado("estados", "ativo")?);
                self.escrever("estado", "ativo", Some(d), ts)
            }
        }
    }

    /// Junta os documentos de uma cópia (mensagem de erro pronta a mostrar).
    pub fn importar(&mut self, nome: &str, pacote: &Value) -> Result<(), String> {
        let formato = pacote.get("formato").and_then(Value::as_str);
        let parte = match formato {
            // Cópia completa do servidor (feita todas as noites): usa só a parte desta conta.
            Some("treinos-v2") => pacote
                .get("contas")
                .and_then(Value::as_array)
                .and_then(|l| l.iter().find(|c| c.get("nome").and_then(Value::as_str) == Some(nome)))
                .ok_or("Esta cópia não tem dados da tua conta")?,
            Some("treinos-v1") => pacote,
            _ => return Err("Ficheiro de cópia inválido".into()),
        };
        for c in COLECOES {
            for doc in parte.get(c).and_then(Value::as_array).into_iter().flatten() {
                let Some(doc) = doc.as_object() else { continue };
                let id = match doc.get("id") {
                    Some(Value::String(s)) => s.clone(),
                    Some(Value::Number(n)) => n.to_string(),
                    _ => continue,
                };
                if !id_valido(&id) {
                    continue;
                }
                let ts = self.guardado(c, &id).map(Self::ts_servidor).map_err(|e| e.to_string())?;
                self.escrever(c, &id, Some(doc), ts).map_err(|e| e.to_string())?;
            }
        }
        Ok(())
    }
}

// ---------- leitura ----------

/// `GET /api/dados` e `/api/exportar`: todos os documentos vivos. Devolve o objeto JSON ainda por fechar.
pub fn tudo(con: &mut Connection, uid: i64) -> Res<String> {
    let tx = con.transaction()?; // a mesma fotografia para todas as coleções e para o contador
    let mut s = String::with_capacity(64 * 1024);
    s.push('{');
    for c in COLECOES {
        let _ = write!(s, "\"{c}\":[");
        let mut st = tx.prepare_cached(&format!("SELECT dados FROM {c} WHERE uid=? AND apagado=0 ORDER BY rowid"))?;
        let mut linhas = st.query([uid])?;
        let mut primeiro = true;
        while let Some(l) = linhas.next()? {
            if !std::mem::take(&mut primeiro) {
                s.push(',');
            }
            s.push_str(l.get_ref(0)?.as_str()?);
        }
        s.push_str("],");
    }
    let ativo: Option<String> = tx
        .prepare_cached("SELECT dados FROM estados WHERE uid=? AND id='ativo' AND apagado=0")?
        .query_row([uid], |r| r.get(0))
        .optional()?;
    let _ = write!(s, "\"ativo\":{},\"seq\":{},\"agora\":{}", ativo.as_deref().unwrap_or("null"), seq_atual(&tx, uid)?, agora());
    Ok(s)
}

fn linha(r: &rusqlite::Row) -> Res<Linha> {
    let c: String = r.get(0)?;
    Ok(Linha {
        colecao: TABELAS.iter().find(|(x, _)| *x == c).map(|(x, _)| *x).unwrap_or("?"),
        id: r.get(1)?,
        dados: r.get(2)?,
        ts: r.get::<_, Option<f64>>(3)?.unwrap_or(0.0),
        apagado: r.get::<_, i64>(4)? != 0,
        seq: r.get(5)?,
    })
}

/// Documentos com `seq > desde`, por ordem, e se ficaram alguns de fora.
fn desde_seq(con: &Connection, uid: i64, desde: i64, limite: usize) -> Res<(Vec<Linha>, bool)> {
    static SQL: std::sync::LazyLock<String> = std::sync::LazyLock::new(|| {
        let partes = TABELAS.map(|(c, t)| {
            format!("SELECT '{c}', id, dados, ts, apagado, seq FROM {t} WHERE uid=?1 AND seq>?2")
        });
        format!("{} ORDER BY 6 LIMIT ?3", partes.join(" UNION ALL "))
    });
    let mut v = con
        .prepare_cached(&SQL)?
        .query_map(params![uid, desde, limite as i64 + 1], linha)?
        .collect::<Res<Vec<_>>>()?;
    let mais = v.len() > limite;
    v.truncate(limite);
    Ok((v, mais))
}

/// Primeiro evento de uma ligação: o contador atual e, se a app disse até onde já tem, o que lhe falta.
pub fn desde_a_ligacao(con: &Connection, uid: i64, desde: i64) -> Res<(i64, Option<String>)> {
    let atual = seq_atual(con, uid)?;
    if desde >= atual {
        return Ok((atual, None));
    }
    let (docs, mais) = desde_seq(con, uid, desde, 200)?;
    if mais || docs.iter().map(|d| d.dados.len()).sum::<usize>() > MAX_BYTES_EVENTO {
        return Ok((atual, None));
    }
    Ok((atual, Some(lista_docs(&docs))))
}

// ---------- sincronização ----------

pub struct Mudanca {
    colecao: &'static str,
    id: String,
    ts: f64,
    dados: Option<Map<String, Value>>,
}

pub struct PedidoSync {
    pub desde: i64,
    pub mudancas: Vec<Mudanca>,
    /// false: a app não quer de volta os documentos que acabou de enviar, só a confirmação.
    pub eco: bool,
}

/// Confere o pedido de `/api/sync`; em erro, a mensagem para a app.
pub fn validar_sync(corpo: Value) -> Result<PedidoSync, String> {
    let Value::Object(mut o) = corpo else { return Err("Pedido inválido".into()) };
    let desde = match o.get("desde") {
        None => 0,
        Some(v) => v.as_i64().filter(|n| *n >= 0).ok_or("Pedido inválido: \"desde\" tem de ser um número inteiro")?,
    };
    let eco = o.get("eco").and_then(Value::as_bool).unwrap_or(true);
    let lista = match o.remove("mudancas") {
        None | Some(Value::Null) => Vec::new(),
        Some(Value::Array(l)) => l,
        Some(_) => return Err("Pedido inválido: \"mudancas\" tem de ser uma lista".into()),
    };
    if lista.len() > SYNC_MAX_MUDANCAS {
        return Err(format!("Demasiadas mudanças num pedido (máximo {SYNC_MAX_MUDANCAS})"));
    }
    let mut mudancas = Vec::with_capacity(lista.len());
    for (i, m) in lista.into_iter().enumerate() {
        let erro = |porque: &str| format!("Mudança n.º {} inválida{porque}", i + 1);
        let Value::Object(mut m) = m else { return Err(erro("")) };
        let colecao = m
            .get("colecao")
            .and_then(Value::as_str)
            .and_then(|c| TABELAS.iter().find(|(x, _)| *x == c))
            .map(|(c, _)| *c)
            .ok_or_else(|| erro(": coleção desconhecida"))?;
        let id = match m.get("id").and_then(Value::as_str) {
            Some(id) if id_valido(id) && (colecao != "estado" || id == "ativo") => id.to_owned(),
            _ => return Err(erro(": id inválido")),
        };
        let ts = m.get("ts").and_then(Value::as_f64).filter(|t| t.is_finite() && *t >= 0.0).ok_or_else(|| erro(": ts inválido"))?;
        let apagado = match m.get("apagado") {
            None => false,
            Some(Value::Bool(b)) => *b,
            Some(v) => match v.as_i64() {
                Some(0) => false,
                Some(1) => true,
                _ => return Err(erro(": apagado inválido")),
            },
        };
        let dados = if apagado {
            None
        } else {
            let Some(Value::Object(mut d)) = m.remove("dados") else { return Err(erro(": dados têm de ser um objeto")) };
            if colecao != "estado" {
                d.insert("id".into(), id.clone().into());
            }
            Some(d)
        };
        mudancas.push(Mudanca { colecao, id, ts, dados });
    }
    Ok(PedidoSync { desde, mudancas, eco })
}

/// Aplica as mudanças (ganha o `ts` mais recente) numa só transação e devolve o que mudou desde `desde`.
pub fn sincronizar(con: &mut Connection, uid: i64, p: PedidoSync, origem: Option<String>) -> Res<(String, Option<Aviso>)> {
    let mut g = Gravacao::nova(con, uid)?;
    let mut aplicadas = 0;
    let mut rejeitadas: Vec<(&'static str, String)> = Vec::new();
    for m in &p.mudancas {
        let t = tabela(m.colecao).expect("coleção");
        // O servidor tem uma versão mais recente, ou é um treino em curso que já foi terminado.
        let velha = g.guardado(t, &m.id)?.is_some_and(|(ts, _)| m.ts < ts);
        if velha || (m.colecao == "estado" && m.dados.as_ref().map_or(Ok(false), |d| g.treino_terminado(d))?) {
            rejeitadas.push((m.colecao, m.id.clone()));
            continue;
        }
        g.escrever(m.colecao, &m.id, m.dados.as_ref(), m.ts)?;
        aplicadas += 1;
    }
    let atual = g.seq;
    // A app conhece um contador que o servidor não tem (ex.: cópia reposta): manda tudo.
    let desde = if p.desde > atual { 0 } else { p.desde };
    let (docs, mais) = desde_seq(&g.tx, uid, desde, SYNC_MAX_DEVOLVER)?;
    let seq = docs.last().map_or(atual, |l| l.seq);

    // Sem eco: os documentos que este pedido gravou voltam só como confirmação (a app já os tem).
    let proprios: HashSet<(&str, &str)> =
        if p.eco { HashSet::new() } else { p.mudancas.iter().map(|m| (m.colecao, m.id.as_str())).collect() };
    let e_eco = |l: &&Linha| l.seq > g.antes && proprios.contains(&(l.colecao, l.id.as_str()));

    // Para as mudanças rejeitadas, a app recebe a versão do servidor mesmo que já a conhecesse.
    let mut extra: Vec<Linha> = Vec::new();
    let mut vistas = HashSet::new();
    for (c, id) in &rejeitadas {
        if !vistas.insert((*c, id.as_str())) || docs.iter().any(|d| d.colecao == *c && d.id == *id) {
            continue;
        }
        let sql = format!(
            "SELECT '{c}', id, dados, ts, apagado, seq FROM {} WHERE uid=? AND id=? AND seq<=?",
            tabela(c).expect("coleção")
        );
        extra.extend(g.tx.prepare_cached(&sql)?.query_row(params![uid, id, desde], linha).optional()?);
    }
    extra.sort_by_key(|l| l.seq);

    let mut s = String::with_capacity(1024);
    let _ = write!(s, "{{\"seq\":{seq},\"aplicadas\":{aplicadas},\"rejeitadas\":[");
    for (i, (c, id)) in rejeitadas.iter().enumerate() {
        let _ = write!(s, "{}{{\"colecao\":\"{c}\",\"id\":\"{id}\"}}", if i > 0 { "," } else { "" });
    }
    s.push_str("],\"mudancas\":");
    s.push_str(&lista_docs(extra.iter().chain(docs.iter().filter(|l| !e_eco(l)))));
    if !p.eco {
        s.push_str(",\"confirmadas\":[");
        for (i, l) in docs.iter().filter(e_eco).enumerate() {
            let _ = write!(s, "{}{{\"colecao\":\"{}\",\"id\":\"{}\",\"ts\":", if i > 0 { "," } else { "" }, l.colecao, l.id);
            escrever_ts(&mut s, l.ts);
            let _ = write!(s, ",\"seq\":{}}}", l.seq);
        }
        s.push(']');
    }
    let _ = write!(s, ",\"mais\":{mais},\"agora\":{}}}", agora());
    drop(proprios);
    Ok((s, g.terminar(origem)?))
}

/// `/api/sync` sem mudanças: só o que há de novo desde `desde`.
pub fn so_receber(con: &Connection, uid: i64, p: &PedidoSync) -> Res<(String, i64)> {
    let tx = con.unchecked_transaction()?;
    let atual = seq_atual(&tx, uid)?;
    let desde = if p.desde > atual { 0 } else { p.desde };
    let (docs, mais) = desde_seq(&tx, uid, desde, SYNC_MAX_DEVOLVER)?;
    let seq = docs.last().map_or(atual, |l| l.seq);
    let s = format!(
        "{{\"seq\":{seq},\"aplicadas\":0,\"rejeitadas\":[],\"mudancas\":{}{},\"mais\":{mais},\"agora\":{}}}",
        lista_docs(&docs),
        if p.eco { "" } else { ",\"confirmadas\":[]" },
        agora()
    );
    Ok((s, seq))
}
