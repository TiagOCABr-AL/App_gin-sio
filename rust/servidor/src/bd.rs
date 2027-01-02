//! Base de dados SQLite: abertura, esquema e migração automática (o mesmo esquema do `server.py`).

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use rusqlite::{Connection, OpenFlags, OptionalExtension, backup::Backup, params};

pub const COLECOES: [&str; 5] = ["rotinas", "treinos", "exercicios", "medidas", "definicoes"];
/// Coleções sincronizadas e as suas tabelas. A de "estado" chama-se "estados" porque "estado" já guarda
/// as opções do servidor.
pub const TABELAS: [(&str, &str); 6] = [
    ("rotinas", "rotinas"),
    ("treinos", "treinos"),
    ("exercicios", "exercicios"),
    ("medidas", "medidas"),
    ("definicoes", "definicoes"),
    ("estado", "estados"),
];
pub const SESSAO_DIAS: i64 = 180;

pub type Res<T> = rusqlite::Result<T>;

pub fn tabela(colecao: &str) -> Option<&'static str> {
    TABELAS.iter().find(|(c, _)| *c == colecao).map(|(_, t)| *t)
}

/// Segundos desde 1970, como `time.time()`.
pub fn agora() -> f64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs_f64()).unwrap_or(0.0)
}

pub fn agora_ms() -> i64 {
    (agora() * 1000.0) as i64
}

/// Duas ligações abertas durante toda a vida do servidor: uma escreve (uma transação de cada vez), a outra só lê.
/// Em modo WAL, quem lê nunca espera por quem escreve.
pub struct Bd {
    pub pasta: PathBuf,
    escrita: Mutex<Connection>,
    leitura: Mutex<Connection>,
}

fn abrir(caminho: &Path) -> Res<Connection> {
    let con = Connection::open(caminho)?;
    con.busy_timeout(Duration::from_secs(10))?;
    con.pragma_update(None, "journal_mode", "WAL")?;
    con.pragma_update(None, "foreign_keys", "ON")?;
    // FULL: cada gravação confirmada está mesmo no disco. Custa 1 a 5 ms num SSD e evita perder a última série
    // marcada se a energia falhar.
    con.pragma_update(None, "synchronous", "FULL")?;
    con.set_prepared_statement_cache_capacity(64);
    Ok(con)
}

impl Bd {
    pub fn abrir(pasta: &Path) -> Result<Bd, String> {
        std::fs::create_dir_all(pasta).map_err(|e| format!("{}: {e}", pasta.display()))?;
        let ficheiro = pasta.join("treinos.db");
        preparar(pasta, &ficheiro).map_err(|e| e.to_string())?;
        let escrita = abrir(&ficheiro).map_err(|e| e.to_string())?;
        let leitura = abrir(&ficheiro).map_err(|e| e.to_string())?;
        leitura.pragma_update(None, "query_only", "ON").map_err(|e| e.to_string())?;
        Ok(Bd { pasta: pasta.to_path_buf(), escrita: Mutex::new(escrita), leitura: Mutex::new(leitura) })
    }

    // Um pânico a meio de uma transação desfaz a transação (o `Transaction` faz ROLLBACK ao ser largado), por isso
    // o trinco "envenenado" pode continuar a ser usado.
    pub fn escrita(&self) -> MutexGuard<'_, Connection> {
        self.escrita.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub fn leitura(&self) -> MutexGuard<'_, Connection> {
        self.leitura.lock().unwrap_or_else(|e| e.into_inner())
    }

    /// Passa o diário (WAL) para dentro do `treinos.db`, para que o ficheiro principal esteja sempre completo
    /// quando o servidor está parado ou sem uso.
    pub fn arrumar(&self) {
        let con = self.escrita();
        let _ = con.query_row("PRAGMA wal_checkpoint(TRUNCATE)", [], |_| Ok(()));
    }
}

fn colunas(con: &Connection, tabela: &str) -> Res<Vec<String>> {
    let mut st = con.prepare(&format!("PRAGMA table_info({tabela})"))?;
    st.query_map([], |r| r.get::<_, String>(1))?.collect()
}

fn ddl_colecao(tabela: &str) -> String {
    format!(
        "CREATE TABLE IF NOT EXISTS {tabela} (uid INTEGER NOT NULL, id TEXT NOT NULL, \
         dados TEXT NOT NULL, atualizado REAL NOT NULL, ts REAL, apagado INTEGER NOT NULL DEFAULT 0, \
         seq INTEGER, PRIMARY KEY (uid, id))"
    )
}

fn copia_seguranca(con: &Connection, pasta: &Path, prefixo: &str, motivo: &str) -> Res<()> {
    let copia = pasta.join(format!("{prefixo}-{}.db", jiff::Zoned::now().strftime("%Y-%m-%d-%H%M%S")));
    let mut destino = Connection::open(&copia)?;
    Backup::new(con, &mut destino)?.run_to_completion(1000, Duration::ZERO, None)?;
    println!("Cópia de segurança {motivo}: {}", copia.display());
    Ok(())
}

/// Cria o que falta e converte bases de dados antigas. Uma só transação: aplica-se tudo ou nada.
fn preparar(pasta: &Path, ficheiro: &Path) -> Res<()> {
    let novo = !ficheiro.exists();
    let mut con = abrir(ficheiro)?;
    let tabelas: Vec<String> = con
        .prepare("SELECT name FROM sqlite_master WHERE type='table'")?
        .query_map([], |r| r.get(0))?
        .collect::<Res<_>>()?;
    let existe = |t: &str| tabelas.iter().any(|x| x == t);
    let mut antigas = Vec::new();
    let mut sem_sync = false;
    for c in COLECOES {
        if existe(c) {
            let cols = colunas(&con, c)?;
            if !cols.iter().any(|x| x == "uid") {
                antigas.push(c);
            }
            sem_sync |= !cols.iter().any(|x| x == "seq");
        }
    }
    if !novo {
        if !antigas.is_empty() {
            copia_seguranca(&con, pasta, "treinos-antes-das-contas", "antes de criar as contas")?;
        } else if sem_sync || existe("ativos") {
            copia_seguranca(&con, pasta, "treinos-antes-da-sincronizacao", "antes de preparar a sincronização")?;
        }
    }

    let tx = con.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
    tx.execute_batch(
        "CREATE TABLE IF NOT EXISTS estado (chave TEXT PRIMARY KEY, valor TEXT NOT NULL);
         CREATE TABLE IF NOT EXISTS utilizadores (
            id INTEGER PRIMARY KEY AUTOINCREMENT, nome TEXT NOT NULL UNIQUE, senha TEXT NOT NULL,
            admin INTEGER NOT NULL DEFAULT 0, criado REAL NOT NULL, perfil TEXT NOT NULL DEFAULT '{}');
         CREATE TABLE IF NOT EXISTS sessoes (
            token TEXT PRIMARY KEY, uid INTEGER NOT NULL, criado REAL NOT NULL, visto REAL NOT NULL, agente TEXT);
         CREATE TABLE IF NOT EXISTS seqs (uid INTEGER PRIMARY KEY, valor INTEGER NOT NULL);",
    )?;
    // Partilha dos treinos com as outras contas: 1 = sim, 0 = não, vazio = ainda não escolheu (vale PARTILHA_INICIAL).
    if !colunas(&tx, "utilizadores")?.iter().any(|x| x == "partilha") {
        tx.execute_batch("ALTER TABLE utilizadores ADD COLUMN partilha INTEGER")?;
    }
    // Os dados que já existiam passam a pertencer ao utilizador n.º 1 (a primeira conta criada).
    for c in COLECOES {
        let antiga = antigas.contains(&c);
        if antiga {
            tx.execute_batch(&format!("ALTER TABLE {c} RENAME TO {c}_antigo"))?;
        }
        tx.execute_batch(&ddl_colecao(c))?;
        if antiga {
            tx.execute_batch(&format!(
                "INSERT INTO {c} (uid, id, dados, atualizado) SELECT 1, id, dados, atualizado FROM {c}_antigo;
                 DROP TABLE {c}_antigo;"
            ))?;
        }
        let cols = colunas(&tx, c)?;
        for (nome, tipo) in [("ts", "REAL"), ("apagado", "INTEGER NOT NULL DEFAULT 0"), ("seq", "INTEGER")] {
            if !cols.iter().any(|x| x == nome) {
                tx.execute_batch(&format!("ALTER TABLE {c} ADD COLUMN {nome} {tipo}"))?;
            }
        }
    }
    tx.execute_batch(&ddl_colecao("estados"))?;
    // Treino em curso de antes das contas (guardado em estado.ativo) -> utilizador n.º 1.
    let ativo: Option<String> =
        tx.query_row("SELECT valor FROM estado WHERE chave='ativo'", [], |r| r.get(0)).optional()?;
    if let Some(dados) = ativo {
        tx.execute(
            "INSERT OR REPLACE INTO estados (uid, id, dados, atualizado) VALUES (1, 'ativo', ?, ?)",
            params![dados, agora()],
        )?;
        tx.execute("DELETE FROM estado WHERE chave='ativo'", [])?;
    }
    // Tabela antiga dos treinos em curso -> coleção "estado", documento "ativo".
    if existe("ativos") {
        tx.execute(
            "INSERT OR IGNORE INTO estados (uid, id, dados, atualizado) SELECT uid, 'ativo', dados, ? FROM ativos",
            [agora()],
        )?;
        tx.execute_batch("DROP TABLE ativos")?;
    }
    for (_, t) in TABELAS {
        tx.execute_batch(&format!(
            "UPDATE {t} SET ts = CAST(atualizado * 1000 AS INTEGER) WHERE ts IS NULL;
             CREATE INDEX IF NOT EXISTS {t}_uid_seq ON {t}(uid, seq);"
        ))?;
    }
    numerar(&tx)?;
    tx.execute_batch(
        "CREATE INDEX IF NOT EXISTS sessoes_uid ON sessoes(uid);
         DELETE FROM estado WHERE chave='segredo';",
    )?;
    tx.execute("DELETE FROM sessoes WHERE visto < ?", [agora() - (SESSAO_DIAS * 86400) as f64])?;
    tx.commit()
}

/// Dá `seq` aos documentos que ainda não têm, por ordem de `atualizado`, e acerta os contadores.
fn numerar(con: &Connection) -> Res<()> {
    let mut sem: Vec<(i64, f64, usize, i64)> = Vec::new();
    let mut maximos: HashMap<i64, i64> = HashMap::new();
    let mut subir = |uid: i64, v: i64| {
        let m = maximos.entry(uid).or_insert(0);
        *m = (*m).max(v);
    };
    for (i, (_, t)) in TABELAS.iter().enumerate() {
        let mut st = con.prepare(&format!("SELECT uid, atualizado, rowid FROM {t} WHERE seq IS NULL"))?;
        let linhas = st.query_map([], |r| Ok((r.get(0)?, r.get(1)?, i, r.get(2)?)))?;
        for l in linhas {
            sem.push(l?);
        }
        let mut st = con.prepare(&format!("SELECT uid, MAX(seq) FROM {t} WHERE seq IS NOT NULL GROUP BY uid"))?;
        for l in st.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))? {
            let (uid, m) = l?;
            subir(uid, m);
        }
    }
    let mut st = con.prepare("SELECT uid, valor FROM seqs")?;
    for l in st.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))? {
        let (uid, v) = l?;
        subir(uid, v);
    }
    sem.sort_by(|a, b| a.0.cmp(&b.0).then(a.1.total_cmp(&b.1)).then(a.2.cmp(&b.2)).then(a.3.cmp(&b.3)));
    for (uid, _, i, rid) in sem {
        let m = maximos.entry(uid).or_insert(0);
        *m += 1;
        con.execute(&format!("UPDATE {} SET seq=? WHERE rowid=?", TABELAS[i].1), params![*m, rid])?;
    }
    for (uid, valor) in maximos {
        con.execute(
            "INSERT INTO seqs (uid, valor) VALUES (?, ?) \
             ON CONFLICT(uid) DO UPDATE SET valor=MAX(valor, excluded.valor)",
            params![uid, valor],
        )?;
    }
    Ok(())
}

/// `--verificar`: confirma, sem escrever nada, que este programa consegue ler a base de dados que lá está.
/// O `server.py` corre isto antes de passar o serviço para o servidor em Rust.
pub fn verificar(pasta: &Path) -> Result<String, String> {
    let ficheiro = pasta.join("treinos.db");
    if !ficheiro.exists() {
        return Ok("base de dados nova".into());
    }
    let con = Connection::open_with_flags(&ficheiro, OpenFlags::SQLITE_OPEN_READ_WRITE)
        .map_err(|e| format!("não consegui abrir {}: {e}", ficheiro.display()))?;
    let erro = |e: rusqlite::Error| e.to_string();
    con.busy_timeout(Duration::from_secs(10)).map_err(erro)?;
    con.pragma_update(None, "query_only", "ON").map_err(erro)?;
    let estado: String = con.query_row("PRAGMA quick_check", [], |r| r.get(0)).map_err(erro)?;
    if estado != "ok" {
        return Err(format!("a base de dados tem erros: {estado}"));
    }
    let tabelas: Vec<String> = con
        .prepare("SELECT name FROM sqlite_master WHERE type='table'")
        .and_then(|mut s| s.query_map([], |r| r.get(0))?.collect())
        .map_err(erro)?;
    let mut n = 0;
    for (_, t) in TABELAS {
        if !tabelas.iter().any(|x| x == t) {
            continue;
        }
        let mut st = con.prepare(&format!("SELECT id, dados FROM {t}")).map_err(erro)?;
        let mut linhas = st.query([]).map_err(erro)?;
        while let Some(l) = linhas.next().map_err(erro)? {
            let id: String = l.get(0).map_err(erro)?;
            let dados: String = l.get(1).map_err(erro)?;
            serde_json::from_str::<serde_json::Value>(&dados).map_err(|e| format!("documento {t}/{id} ilegível: {e}"))?;
            n += 1;
        }
    }
    Ok(format!("{n} documentos lidos sem erros"))
}
