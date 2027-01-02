//! Contas, palavras-passe, sessões e limite de tentativas.

use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use rusqlite::{Connection, OptionalExtension, params};
use scrypt::{Params, scrypt};
use serde_json::{Map, Value, json};
use sha2::{Digest, Sha256};

use crate::bd::{Res, SESSAO_DIAS, TABELAS, agora};

// Palavras-passe: scrypt (resistente a ataques com placas gráficas), com sal próprio. N = 2^15.
const SCRYPT_LOG_N: u8 = 15;
const SCRYPT_R: u32 = 8;
const SCRYPT_P: u32 = 1;

// Limite de tentativas: 5 falhas seguidas no mesmo nome ou 20 do mesmo endereço em 15 minutos bloqueiam novas
// tentativas durante 15 minutos.
const JANELA: Duration = Duration::from_secs(15 * 60);
const HORA: Duration = Duration::from_secs(3600);
pub const MAX_FALHAS_NOME: usize = 5;
pub const MAX_FALHAS_IP: usize = 20;
pub const MAX_CONTAS_IP_HORA: usize = 5;

pub struct Conta {
    pub id: i64,
    pub nome: String,
    pub admin: bool,
    pub criado: f64,
    pub perfil: Value,
    /// Mostra os seus treinos às outras contas.
    pub partilha: bool,
}

// ---------- utilitários ----------

fn aleatorio<const N: usize>() -> [u8; N] {
    let mut b = [0u8; N];
    getrandom::fill(&mut b).expect("o sistema não deu números aleatórios");
    b
}

fn hex(b: &[u8]) -> String {
    use std::fmt::Write;
    b.iter().fold(String::with_capacity(b.len() * 2), |mut s, x| {
        let _ = write!(s, "{x:02x}");
        s
    })
}

fn de_hex(t: &str) -> Option<Vec<u8>> {
    if !t.len().is_multiple_of(2) || !t.is_ascii() {
        return None;
    }
    (0..t.len()).step_by(2).map(|i| u8::from_str_radix(&t[i..i + 2], 16).ok()).collect()
}

/// Token de sessão: 32 bytes em base64 para URL, sem `=` (43 caracteres).
fn token_novo() -> String {
    const ALFABETO: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    let b: [u8; 32] = aleatorio();
    let mut s = String::with_capacity(43);
    for g in b.chunks(3) {
        let n = (u32::from(g[0]) << 16) | (u32::from(*g.get(1).unwrap_or(&0)) << 8) | u32::from(*g.get(2).unwrap_or(&0));
        for i in 0..=g.len() {
            s.push(ALFABETO[((n >> (18 - 6 * i)) & 63) as usize] as char);
        }
    }
    s
}

pub fn senha_temporaria() -> String {
    (0..3).map(|_| hex(&aleatorio::<2>())).collect::<Vec<_>>().join("-")
}

pub fn resumo(token: &str) -> String {
    hex(&Sha256::digest(token.as_bytes()))
}

// ---------- palavras-passe ----------

/// O scrypt ocupa 32 MB por cálculo: um de cada vez, para muitas tentativas de entrada não esgotarem a memória.
static UM_DE_CADA_VEZ: Mutex<()> = Mutex::new(());

fn calcular(senha: &str, sal: &[u8], log_n: u8, r: u32, p: u32, saida: &mut [u8]) -> bool {
    let _vez = UM_DE_CADA_VEZ.lock().unwrap_or_else(|e| e.into_inner());
    Params::new(log_n, r, p).is_ok_and(|par| scrypt(senha.as_bytes(), sal, &par, saida).is_ok())
}

pub fn fazer_hash(senha: &str) -> String {
    let sal: [u8; 16] = aleatorio();
    let mut h = [0u8; 64];
    assert!(calcular(senha, &sal, SCRYPT_LOG_N, SCRYPT_R, SCRYPT_P, &mut h), "scrypt falhou");
    format!("scrypt${}${SCRYPT_R}${SCRYPT_P}${}${}", 1u32 << SCRYPT_LOG_N, hex(&sal), hex(&h))
}

/// Compara com o hash guardado (`scrypt$N$r$p$sal$hash`). Sem conta (None) calcula na mesma, para o tempo de
/// resposta não revelar se um nome existe.
pub fn confere(senha: &str, guardado: Option<&str>) -> bool {
    let lido = guardado.and_then(|g| {
        let p: Vec<&str> = g.split('$').collect();
        let [_, n, r, pp, sal, h] = p[..] else { return None };
        let n: u32 = n.parse().ok().filter(|n: &u32| n.is_power_of_two() && *n <= 1 << 17)?;
        Some((n.trailing_zeros() as u8, r.parse().ok()?, pp.parse().ok()?, de_hex(sal)?, de_hex(h)?))
    });
    let Some((log_n, r, p, sal, h)) = lido.filter(|l| l.4.len() == 64) else {
        calcular(senha, &aleatorio::<16>(), SCRYPT_LOG_N, SCRYPT_R, SCRYPT_P, &mut [0u8; 64]);
        return false;
    };
    let mut c = [0u8; 64];
    // Comparação em tempo constante.
    calcular(senha, &sal, log_n, r, p, &mut c) && c.iter().zip(&h).fold(0u8, |d, (a, b)| d | (a ^ b)) == 0
}

pub fn senha_valida(senha: Option<&str>, nome: &str) -> Result<(), &'static str> {
    let Some(s) = senha.filter(|s| s.chars().count() >= 8) else {
        return Err("A palavra-passe tem de ter pelo menos 8 caracteres.");
    };
    if s.chars().count() > 200 {
        return Err("A palavra-passe é demasiado comprida.");
    }
    if !nome.is_empty() && s.to_lowercase() == nome.to_lowercase() {
        return Err("A palavra-passe não pode ser igual ao nome de utilizador.");
    }
    Ok(())
}

pub fn nome_valido(nome: &str) -> bool {
    (3..=30).contains(&nome.len())
        && nome.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || matches!(b, b'.' | b'_' | b'-'))
}

// ---------- limite de tentativas ----------

#[derive(Default)]
pub struct Tentativas(Mutex<HashMap<String, Vec<Instant>>>);

impl Tentativas {
    fn contar(&self, chave: &str, janela: Duration) -> usize {
        let m = self.0.lock().unwrap_or_else(|e| e.into_inner());
        m.get(chave).map_or(0, |l| l.iter().filter(|t| t.elapsed() < janela).count())
    }

    pub fn bloqueado(&self, pares: &[(&str, usize)]) -> bool {
        pares.iter().any(|(k, limite)| self.contar(k, JANELA) >= *limite)
    }

    pub fn contas_a_mais(&self, chave: &str) -> bool {
        self.contar(chave, HORA) >= MAX_CONTAS_IP_HORA
    }

    pub fn falhou(&self, chaves: &[&str]) {
        let mut m = self.0.lock().unwrap_or_else(|e| e.into_inner());
        if m.len() > 1000 {
            m.retain(|_, l| l.iter().any(|t| t.elapsed() < HORA));
        }
        for k in chaves {
            let l = m.entry((*k).to_owned()).or_default();
            l.retain(|t| t.elapsed() < HORA);
            l.push(Instant::now());
        }
    }

    pub fn limpar(&self, chave: &str) {
        self.0.lock().unwrap_or_else(|e| e.into_inner()).remove(chave);
    }
}

// ---------- contas ----------

pub fn num_contas(con: &Connection) -> Res<i64> {
    con.prepare_cached("SELECT COUNT(*) FROM utilizadores")?.query_row([], |r| r.get(0))
}

pub fn registos_abertos(con: &Connection) -> Res<bool> {
    let v: Option<String> =
        con.prepare_cached("SELECT valor FROM estado WHERE chave='registos'")?.query_row([], |r| r.get(0)).optional()?;
    Ok(v.is_none_or(|v| v == "1"))
}

/// Cria a conta. A primeira é a n.º 1: fica com os dados de antes das contas e gere as outras.
/// None se o nome já existir; senão (uid, primeira).
pub fn criar_conta(con: &mut Connection, nome: &str, hash: &str) -> Res<Option<(i64, bool)>> {
    let tx = con.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
    let primeira = num_contas(&tx)? == 0;
    if tx.query_row("SELECT 1 FROM utilizadores WHERE nome=?", [nome], |_| Ok(())).optional()?.is_some() {
        return Ok(None);
    }
    let uid = if primeira {
        tx.execute(
            "INSERT INTO utilizadores (id, nome, senha, admin, criado) VALUES (1, ?, ?, 1, ?)",
            params![nome, hash, agora()],
        )?;
        1
    } else {
        tx.execute(
            "INSERT INTO utilizadores (nome, senha, admin, criado) VALUES (?, ?, 0, ?)",
            params![nome, hash, agora()],
        )?;
        tx.last_insert_rowid()
    };
    tx.commit()?;
    Ok(Some((uid, primeira)))
}

pub fn conta(con: &Connection, uid: i64) -> Res<Option<Conta>> {
    con.prepare_cached("SELECT id, nome, admin, criado, perfil, partilha FROM utilizadores WHERE id=?")?
        .query_row([uid], |r| {
            let perfil: Option<String> = r.get(4)?;
            Ok(Conta {
                id: r.get(0)?,
                nome: r.get(1)?,
                admin: r.get::<_, i64>(2)? != 0,
                criado: r.get(3)?,
                perfil: perfil.and_then(|p| serde_json::from_str(&p).ok()).unwrap_or_else(|| json!({})),
                partilha: r.get::<_, Option<bool>>(5)?.unwrap_or(crate::partilha::PARTILHA_INICIAL),
            })
        })
        .optional()
}

pub fn lista_contas(con: &Connection) -> Res<Value> {
    let mut st = con.prepare_cached(
        "SELECT u.id, u.nome, u.admin, u.criado, \
         (SELECT COUNT(*) FROM treinos t WHERE t.uid=u.id AND t.apagado=0), \
         (SELECT MAX(visto) FROM sessoes s WHERE s.uid=u.id) \
         FROM utilizadores u ORDER BY u.id",
    )?;
    let l = st
        .query_map([], |r| {
            Ok(json!({
                "id": r.get::<_, i64>(0)?, "nome": r.get::<_, String>(1)?, "admin": r.get::<_, i64>(2)? != 0,
                "criado": r.get::<_, f64>(3)?, "treinos": r.get::<_, i64>(4)?, "visto": r.get::<_, Option<f64>>(5)?,
            }))
        })?
        .collect::<Res<Vec<_>>>()?;
    Ok(Value::Array(l))
}

pub fn apagar_conta(con: &mut Connection, uid: i64) -> Res<()> {
    let tx = con.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
    for (_, t) in TABELAS {
        tx.execute(&format!("DELETE FROM {t} WHERE uid=?"), [uid])?;
    }
    tx.execute("DELETE FROM seqs WHERE uid=?", [uid])?;
    tx.execute("DELETE FROM sessoes WHERE uid=?", [uid])?;
    tx.execute("DELETE FROM utilizadores WHERE id=?", [uid])?;
    tx.commit()
}

pub fn senha_guardada(con: &Connection, uid: i64) -> Res<Option<String>> {
    con.query_row("SELECT senha FROM utilizadores WHERE id=?", [uid], |r| r.get(0)).optional()
}

/// Muda a palavra-passe e termina as sessões dessa conta (menos `manter`, a de quem a mudou).
pub fn mudar_senha(con: &mut Connection, uid: i64, hash: &str, manter: Option<&str>) -> Res<()> {
    let tx = con.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
    tx.execute("UPDATE utilizadores SET senha=? WHERE id=?", params![hash, uid])?;
    tx.execute("DELETE FROM sessoes WHERE uid=? AND token<>?", params![uid, manter.unwrap_or("")])?;
    tx.commit()
}

// ---------- sessões ----------

pub fn nova_sessao(con: &Connection, uid: i64, agente: &str) -> Res<String> {
    let token = token_novo();
    let t = agora();
    let agente: String = agente.chars().take(200).collect();
    con.execute("INSERT INTO sessoes VALUES (?, ?, ?, ?, ?)", params![resumo(&token), uid, t, t, agente])?;
    Ok(token)
}

pub fn sessao_ativa(con: &Connection, th: &str, uid: i64) -> bool {
    con.prepare_cached("SELECT 1 FROM sessoes WHERE token=? AND uid=?")
        .and_then(|mut s| s.exists(params![th, uid]))
        .unwrap_or(false)
}

pub enum Sessao {
    Nenhuma,
    /// Passou o prazo: apagar.
    Expirada(String),
    /// (uid, hash, precisa de atualizar "visto")
    Ativa(i64, String, bool),
}

pub fn sessao(con: &Connection, token: &str) -> Res<Sessao> {
    let th = resumo(token);
    let linha: Option<(i64, f64)> = con
        .prepare_cached("SELECT uid, visto FROM sessoes WHERE token=?")?
        .query_row([&th], |r| Ok((r.get(0)?, r.get(1)?)))
        .optional()?;
    Ok(match linha {
        None => Sessao::Nenhuma,
        Some((uid, visto)) => {
            let idade = agora() - visto;
            if idade > (SESSAO_DIAS * 86400) as f64 { Sessao::Expirada(th) } else { Sessao::Ativa(uid, th, idade > 3600.0) }
        }
    })
}

// ---------- perfil ----------

const PERFIL_TEXTO: [(&str, usize); 5] =
    [("nome", 60), ("sexo", 30), ("nascimento", 10), ("objetivo", 60), ("experiencia", 30)];

/// Só os campos conhecidos, todos opcionais e com limites. None se não for um objeto.
pub fn limpar_perfil(p: &Value) -> Option<Value> {
    let p = p.as_object()?;
    let mut out = Map::new();
    for (k, maximo) in PERFIL_TEXTO {
        let v: String = p.get(k).and_then(Value::as_str).map(|v| v.trim().chars().take(maximo).collect()).unwrap_or_default();
        if !v.is_empty() && (k != "nascimento" || data_valida(&v)) {
            out.insert(k.into(), v.into());
        }
    }
    if let Some(v) = p.get("altura").and_then(Value::as_f64).filter(|v| (50.0..=260.0).contains(v)) {
        out.insert("altura".into(), json!((v * 10.0).round() / 10.0));
    }
    Some(Value::Object(out))
}

fn data_valida(t: &str) -> bool {
    let b = t.as_bytes();
    b.len() == 10 && b.iter().enumerate().all(|(i, c)| if i == 4 || i == 7 { *c == b'-' } else { c.is_ascii_digit() })
}

#[cfg(test)]
mod testes {
    use super::*;

    #[test]
    fn palavra_passe_ida_e_volta() {
        let h = fazer_hash("senha-de-teste-123");
        assert!(h.starts_with("scrypt$32768$8$1$"));
        assert!(confere("senha-de-teste-123", Some(&h)));
        assert!(!confere("senha-de-teste-124", Some(&h)));
        assert!(!confere("x", None));
        assert!(!confere("x", Some("lixo")));
    }

    #[test]
    fn token_tem_43_caracteres_url() {
        let t = token_novo();
        assert_eq!(t.len(), 43);
        assert!(t.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_'));
        assert_ne!(t, token_novo());
    }

    #[test]
    fn perfil_so_com_campos_validos() {
        let p = json!({"nome": "  Ana ", "sexo": 3, "nascimento": "1990-1-1", "altura": 170.04, "outro": 1});
        assert_eq!(limpar_perfil(&p), Some(json!({"nome": "Ana", "altura": 170.0})));
        assert_eq!(limpar_perfil(&json!([])), None);
        assert_eq!(limpar_perfil(&json!({"altura": true, "nascimento": "1990-01-31"})), Some(json!({"nascimento": "1990-01-31"})));
    }
}
