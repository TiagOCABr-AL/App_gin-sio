//! Canal de eventos: cada ligação a `/api/eventos` recebe as mudanças da sua conta no momento em que são gravadas.

use std::collections::HashMap;
use std::sync::{Mutex, MutexGuard};

use bytes::Bytes;
use tokio::sync::mpsc;

pub const MAX_CONTA: usize = 8;
pub const MAX_TOTAL: usize = 64;
/// Eventos em espera por ligação. Uma ligação que não os consegue escoar é fechada; a app religa e recebe o que falta.
const FILA: usize = 64;
/// Acima disto (ex.: importar o histórico do Hevy) o evento leva só o contador e a app vai buscar o resto.
pub const MAX_BYTES_EVENTO: usize = 256 * 1024;

/// O que mudou numa gravação. `antes` e `seq` são o contador da conta antes e depois.
pub struct Aviso {
    pub antes: i64,
    pub seq: i64,
    /// Documentos gravados (texto JSON de uma lista), ou None se forem demais para um evento.
    pub mudancas: Option<String>,
    /// Dispositivo que gravou: já tem estes dados, só precisa do contador.
    pub origem: Option<String>,
}

pub struct Inscricao {
    pub id: u64,
    pub uid: i64,
    pub rx: mpsc::Receiver<Bytes>,
}

struct Ligacao {
    id: u64,
    sessao: String,
    com_dados: bool,
    dispositivo: Option<String>,
    tx: mpsc::Sender<Bytes>,
}

#[derive(Default)]
struct Dentro {
    proximo: u64,
    fechado: bool,
    contas: HashMap<i64, Vec<Ligacao>>,
}

#[derive(Default)]
pub struct Canal(Mutex<Dentro>);

pub fn evento_simples(seq: i64) -> Bytes {
    Bytes::from(format!("data: {{\"seq\": {seq}}}\n\n"))
}

pub fn evento_com_dados(desde: i64, seq: i64, mudancas: &str) -> Bytes {
    Bytes::from(format!("data: {{\"seq\":{seq},\"desde\":{desde},\"mudancas\":{mudancas}}}\n\n"))
}

/// Para o dispositivo que gravou: já tem os dados, só precisa de saber que foram gravados.
pub fn evento_proprio(desde: i64, seq: i64) -> Bytes {
    Bytes::from(format!("data: {{\"seq\":{seq},\"desde\":{desde},\"proprio\":true}}\n\n"))
}

impl Canal {
    fn d(&self) -> MutexGuard<'_, Dentro> {
        self.0.lock().unwrap_or_else(|e| e.into_inner())
    }

    /// Regista uma ligação nova; None se o servidor já tem ligações a mais. Com demasiadas ligações da mesma
    /// pessoa (ex.: ligações mortas que ainda não deram erro), a mais antiga dá lugar à nova.
    pub fn entrar(&self, uid: i64, sessao: &str, com_dados: bool, dispositivo: Option<String>) -> Option<Inscricao> {
        let mut d = self.d();
        let total: usize = d.contas.values().map(Vec::len).sum();
        let desta = d.contas.get(&uid).map_or(0, Vec::len);
        if d.fechado || (total >= MAX_TOTAL && desta < MAX_CONTA) {
            return None;
        }
        d.proximo += 1;
        let id = d.proximo;
        let lista = d.contas.entry(uid).or_default();
        // O mesmo dispositivo religou-se: a ligação anterior já não serve para nada.
        if dispositivo.is_some() {
            lista.retain(|l| l.dispositivo != dispositivo);
        }
        while lista.len() >= MAX_CONTA {
            lista.remove(0);
        }
        let (tx, rx) = mpsc::channel(FILA);
        lista.push(Ligacao { id, sessao: sessao.to_owned(), com_dados, dispositivo, tx });
        Some(Inscricao { id, uid, rx })
    }

    pub fn sair(&self, uid: i64, id: u64) {
        let mut d = self.d();
        if let Some(l) = d.contas.get_mut(&uid) {
            l.retain(|x| x.id != id);
            if l.is_empty() {
                d.contas.remove(&uid);
            }
        }
    }

    /// Chamar ainda com a ligação de escrita na mão: garante que os eventos saem pela ordem do contador.
    pub fn avisar(&self, uid: i64, a: &Aviso) {
        let mut d = self.d();
        let Some(lista) = d.contas.get_mut(&uid) else { return };
        let simples = evento_simples(a.seq);
        let proprio = evento_proprio(a.antes, a.seq);
        let completo = a.mudancas.as_deref().map(|m| evento_com_dados(a.antes, a.seq, m));
        lista.retain(|l| {
            let propria = a.origem.is_some() && l.dispositivo == a.origem;
            let ev = match &completo {
                _ if !l.com_dados => &simples,
                _ if propria => &proprio,
                Some(c) => c,
                None => &simples,
            };
            l.tx.try_send(ev.clone()).is_ok()
        });
        if lista.is_empty() {
            d.contas.remove(&uid);
        }
    }

    /// Fecha as ligações de sessões que terminaram (saiu, mudou a palavra-passe, conta apagada).
    pub fn rever(&self, uid: i64, ativa: impl Fn(&str) -> bool) {
        let mut d = self.d();
        if let Some(l) = d.contas.get_mut(&uid) {
            l.retain(|x| ativa(&x.sessao));
            if l.is_empty() {
                d.contas.remove(&uid);
            }
        }
    }

    pub fn fechar(&self) {
        let mut d = self.d();
        d.fechado = true;
        d.contas.clear();
    }

    pub fn abertas(&self) -> usize {
        self.d().contas.values().map(Vec::len).sum()
    }
}
