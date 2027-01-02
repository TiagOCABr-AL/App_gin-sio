//! Estado local de uma conta e as regras da sincronização.
//!
//! - **Base**: último estado de cada documento confirmado pelo servidor e o contador (`cursor`) até onde se recebeu.
//! - **Fila**: alterações locais por confirmar, uma por documento, com `ts` maior do que tudo o que se via ao editar.
//! - **O que se vê** = base com a fila por cima. Cada operação devolve só o que mudou ([`Efeitos`]).
//!
//! Ganha o `ts` mais recente, como no servidor: um documento recebido só tira da fila uma alteração mais antiga. O que o
//! servidor recusa sai da fila; se lá houver uma versão mais recente, ela vem na mesma resposta (conflito normal, sem
//! aviso), senão a pessoa é avisada. O treino em curso recusado (já terminado noutro telemóvel) sai sempre em silêncio.
//!
//! Nas notas fixas a fila guarda só as chaves mudadas: duas notas mudadas em telemóveis diferentes ficam as duas.

use std::collections::{BTreeMap, BTreeSet, HashMap};
use std::fmt::Write as _;
use std::sync::{Arc, Mutex, MutexGuard};

use super::armazem::{Armazem, Edicoes, PorEnviar, com_edicoes};
use super::documentos::{Base, Chave, Colecao, Valor};
use super::protocolo::{Evento, Remota, Resposta};
use super::vista::{Mudanca, Vista};
use crate::modelo::{Definicoes, Exercicio, Medida, Notas, Rotina, Treino};

/// Recebendo mais do que isto de uma vez, reescreve-se a base em vez de acrescentar ao diário.
const MAX_DIARIO: usize = 2_000;

/// O que o Kotlin tem de fazer depois de uma operação.
#[derive(Default)]
pub struct Efeitos {
    pub rotinas: Mudanca<Rotina>,
    pub treinos: Mudanca<Treino>,
    pub exercicios: Mudanca<Exercicio>,
    pub medidas: Mudanca<Medida>,
    pub definicoes: Option<Arc<Definicoes>>,
    pub notas: Option<Arc<Notas>>,
    /// Novo treino em curso (ou nenhum).
    pub ativo: Option<Option<Arc<Treino>>>,
    /// Alterações que o servidor recusou, com o motivo que deu.
    pub recusadas: Vec<Option<String>>,
    /// Há coisas novas para enviar.
    pub sincronizar: bool,
    /// Há coisas novas para gravar no telemóvel.
    pub gravar: bool,
}

struct Pendente {
    ts: i64,
    apagado: bool,
    valor: Option<Valor>,
    notas: Option<Edicoes>,
    /// Já pode ser enviada (o treino em curso espera um pouco entre envios).
    pronto: bool,
}

/// Fila de envio: por ordem de escrita, com acesso direto por documento.
#[derive(Default)]
struct Fila {
    ordem: BTreeMap<u64, (Chave, Pendente)>,
    lugar: HashMap<Chave, u64>,
    proximo: u64,
}
impl Fila {
    fn ver(&self, c: &Chave) -> Option<&Pendente> {
        self.ordem.get(self.lugar.get(c)?).map(|x| &x.1)
    }
    fn mudar(&mut self, c: &Chave) -> Option<&mut Pendente> {
        self.ordem.get_mut(self.lugar.get(c)?).map(|x| &mut x.1)
    }
    fn tirar(&mut self, c: &Chave) -> Option<Pendente> {
        self.ordem.remove(&self.lugar.remove(c)?).map(|x| x.1)
    }
    /// Põe no fim; a alteração anterior do mesmo documento desaparece.
    fn por(&mut self, c: Chave, p: Pendente) {
        self.tirar(&c);
        self.lugar.insert(c.clone(), self.proximo);
        self.ordem.insert(self.proximo, (c, p));
        self.proximo += 1;
    }
}

struct Envio {
    ts: i64,
    valor: Option<Valor>,
}

/// Uma sincronização: vários pedidos seguidos, até não haver nada para enviar nem para receber.
struct Ronda {
    max_mudancas: usize,
    max_bytes: usize,
    /// Ainda falta receber.
    mais: bool,
    /// Receber tudo antes de enviar (há notas fixas para juntar às mais recentes).
    so_receber: bool,
    /// Não se envia duas vezes a mesma alteração na mesma ronda.
    enviados: HashMap<Chave, i64>,
    /// Servidor que não diz o que recusa: enviados cujo eco ainda não veio.
    por_confirmar: HashMap<Chave, i64>,
    /// Metades de um lote recusado, por enviar.
    metades: Vec<Vec<(Chave, i64)>>,
    em_voo: Vec<(Chave, Envio)>,
    desde: i64,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Aviso {
    /// Já se sabia.
    Nada,
    /// O evento trazia os documentos e ficaram aplicados.
    Aplicado,
    /// Há novidades que só um pedido de sincronização traz.
    Sincronizar,
}

#[derive(Default)]
pub struct Motor {
    base: HashMap<Chave, Base>,
    fila: Fila,
    cursor: i64,
    ultimo_ts: i64,
    ronda: Option<Ronda>,

    rotinas: Vista<Rotina>,
    treinos: Vista<Treino>,
    exercicios: Vista<Exercicio>,
    medidas: Vista<Medida>,
    definicoes: Arc<Definicoes>,
    notas: Arc<Notas>,
    ativo: Option<Arc<Treino>>,

    // por gravar
    fila_suja: bool,
    cursor_sujo: bool,
    diario: Vec<(Chave, Base)>,
    reescrever: bool,
}

type Mudadas = BTreeSet<(Colecao, String)>;

impl Motor {
    /// Abre o que está guardado no telemóvel. Os efeitos trazem tudo o que há para mostrar.
    pub fn abrir(a: &mut Armazem) -> (Motor, Efeitos) {
        let g = a.ler();
        let mut m = Motor { base: g.docs.into_iter().collect(), cursor: g.cursor, ..Default::default() };
        for p in g.pendentes {
            let valor = p.dados.as_deref().and_then(|d| Valor::ler(&p.chave, d));
            let ilegivel = !p.apagado && p.notas.is_none() && valor.is_none();
            // Já ultrapassado por uma versão confirmada (ex.: corte entre gravar a base e gravar a fila).
            let velho = p.notas.is_none() && m.base.get(&p.chave).is_some_and(|b| p.ts <= b.ts);
            if ilegivel || velho {
                m.fila_suja = true;
                continue;
            }
            m.ultimo_ts = m.ultimo_ts.max(p.ts);
            m.fila.por(p.chave, Pendente { ts: p.ts, apagado: p.apagado, valor, notas: p.notas, pronto: true });
        }
        let todas = m.base.keys().chain(m.fila.lugar.keys()).map(|c| (c.colecao, c.id.clone())).collect();
        let mut e = Efeitos { gravar: m.fila_suja, sincronizar: true, ..Default::default() };
        m.ver(todas, &mut e);
        (m, e)
    }

    /// Nunca houve dados desta conta neste telemóvel.
    pub fn vazio(&self) -> bool {
        self.base.is_empty() && self.cursor == 0 && self.fila.lugar.is_empty()
    }
    pub fn por_enviar(&self) -> usize {
        self.fila.lugar.len()
    }
    pub fn cursor(&self) -> i64 {
        self.cursor
    }

    // ---------- escrever ----------

    /// Alterações locais, todas com o mesmo `ts`. Com `ignorar_iguais`, o que não muda nada não vai para a fila.
    pub fn escrever(&mut self, agora: i64, itens: Vec<(Chave, Option<Valor>)>, pronto: bool, ignorar_iguais: bool) -> Efeitos {
        let mut e = Efeitos::default();
        let reais: Vec<_> = itens.into_iter().filter(|(c, v)| !ignorar_iguais || self.efetivo(c) != *v).collect();
        if reais.is_empty() {
            return e;
        }
        let ts = self.proximo_ts(agora, reais.iter().map(|x| &x.0));
        let mut mudadas = Mudadas::new();
        for (c, valor) in reais {
            mudadas.insert((c.colecao, c.id.clone()));
            self.fila.por(c, Pendente { ts, apagado: valor.is_none(), valor, notas: None, pronto });
        }
        self.fila_suja = true;
        self.ver(mudadas, &mut e);
        e.gravar = true;
        e.sincronizar = pronto;
        e
    }

    /// Notas fixas mudadas, juntas às que já estão na fila.
    pub fn editar_notas(&mut self, agora: i64, edicoes: Edicoes) -> Efeitos {
        let mut e = Efeitos::default();
        let atuais = self.notas_efetivas();
        let reais: Edicoes = edicoes.into_iter().filter(|(k, v)| atuais.get(k) != v.as_ref()).collect();
        if reais.is_empty() {
            return e;
        }
        let c = Chave::notas();
        let ts = self.proximo_ts(agora, [&c]);
        let mut notas = self.fila.tirar(&c).and_then(|p| p.notas).unwrap_or_default();
        notas.extend(reais);
        self.fila.por(c.clone(), Pendente { ts, apagado: false, valor: None, notas: Some(notas), pronto: true });
        self.fila_suja = true;
        self.ver(Mudadas::from([(c.colecao, c.id)]), &mut e);
        e.gravar = true;
        e.sincronizar = true;
        e
    }

    /// O treino em curso à espera passa a poder ser enviado; false se não havia nada à espera.
    pub fn ativo_pronto(&mut self) -> bool {
        self.fila.mudar(&Chave::ativo()).is_some_and(|p| !std::mem::replace(&mut p.pronto, true))
    }

    /// Hora atual, mas sempre maior do que tudo o que se conhece (o relógio pode estar atrasado).
    fn proximo_ts<'a>(&mut self, agora: i64, chaves: impl IntoIterator<Item = &'a Chave>) -> i64 {
        let mut t = agora.max(self.ultimo_ts + 1);
        for c in chaves {
            t = t.max(self.base.get(c).map_or(0, |b| b.ts + 1)).max(self.fila.ver(c).map_or(0, |p| p.ts + 1));
        }
        self.ultimo_ts = t;
        t
    }

    // ---------- ver ----------

    fn efetivo(&self, c: &Chave) -> Option<Valor> {
        match self.fila.ver(c) {
            Some(p) if p.notas.is_some() => Some(Valor::Notas(Arc::new(self.notas_efetivas()))),
            Some(p) => p.valor.clone(),
            None => self.base.get(c)?.valor.clone(),
        }
    }

    fn notas_da_base(&self) -> Option<&Arc<Notas>> {
        match &self.base.get(&Chave::notas())?.valor {
            Some(Valor::Notas(n)) => Some(n),
            _ => None,
        }
    }

    fn notas_efetivas(&self) -> Notas {
        let vazias = Notas::new();
        let base = self.notas_da_base().map_or(&vazias, |n| n);
        match self.fila.ver(&Chave::notas()).and_then(|p| p.notas.as_ref()) {
            Some(ed) => com_edicoes(base, ed),
            None => base.clone(),
        }
    }

    /// Recalcula o que se vê destes documentos e junta aos efeitos o que mudou.
    fn ver(&mut self, mudadas: Mudadas, e: &mut Efeitos) {
        macro_rules! lista {
            ($col:ident, $v:ident, $campo:ident) => {{
                let m: Vec<_> = mudadas
                    .range((Colecao::$col, String::new())..)
                    .take_while(|(c, _)| *c == Colecao::$col)
                    .map(|(c, id)| {
                        let valor = match self.efetivo(&Chave { colecao: *c, id: id.clone() }) {
                            Some(Valor::$v(x)) => Some(x),
                            _ => None,
                        };
                        (id.clone(), valor)
                    })
                    .collect();
                e.$campo = self.$campo.aplicar(m);
            }};
        }
        lista!(Rotinas, Rotina, rotinas);
        lista!(Treinos, Treino, treinos);
        lista!(Exercicios, Exercicio, exercicios);
        lista!(Medidas, Medida, medidas);
        let tocou = |c: Chave| mudadas.contains(&(c.colecao, c.id));
        if tocou(Chave::geral()) {
            let d = match self.efetivo(&Chave::geral()) {
                Some(Valor::Definicoes(d)) => d,
                _ => Arc::default(),
            };
            if d != self.definicoes {
                self.definicoes = d.clone();
                e.definicoes = Some(d);
            }
        }
        if tocou(Chave::notas()) {
            let n = self.notas_efetivas();
            if n != *self.notas {
                self.notas = Arc::new(n);
                e.notas = Some(self.notas.clone());
            }
        }
        if tocou(Chave::ativo()) || !matches!(e.treinos, Mudanca::Nada) {
            // Um treino em curso que já está na lista dos terminados (noutro telemóvel) nunca se mostra.
            let a = match self.efetivo(&Chave::ativo()) {
                Some(Valor::Treino(t)) if !self.treinos.tem(&t.id) => Some(t),
                _ => None,
            };
            if a != self.ativo {
                self.ativo = a.clone();
                e.ativo = Some(a);
            }
        }
    }

    // ---------- sincronizar ----------

    /// Começa uma sincronização (uma que tenha ficado a meio é esquecida). Segue-se [`Motor::pedido`].
    pub fn comecar_ronda(&mut self, max_mudancas: usize, max_bytes: usize) {
        self.ronda = Some(Ronda {
            max_mudancas,
            max_bytes,
            mais: true,
            so_receber: self.fila.ver(&Chave::notas()).is_some(),
            enviados: HashMap::new(),
            por_confirmar: HashMap::new(),
            metades: Vec::new(),
            em_voo: Vec::new(),
            desde: 0,
        });
    }

    /// A sincronização falhou (sem rede, sessão terminada…): o que estava na fila continua lá.
    pub fn largar_ronda(&mut self) {
        self.ronda = None;
    }

    /// Corpo do próximo pedido `POST /api/sync`, ou None quando já está tudo enviado e recebido.
    pub fn pedido(&mut self) -> (Option<String>, Efeitos) {
        let mut e = Efeitos::default();
        let Some(mut r) = self.ronda.take() else { return (None, e) };
        let lote = loop {
            if r.so_receber && r.mais {
                break Vec::new();
            }
            r.so_receber = false;
            if let Some(m) = r.metades.pop() {
                // O que mudou entretanto segue mais tarde, com o `ts` novo.
                let m: Vec<_> = m.into_iter().filter(|(c, ts)| self.fila.ver(c).is_some_and(|p| p.ts == *ts)).map(|x| x.0).collect();
                if m.is_empty() {
                    continue;
                }
                break m;
            }
            let prontos = self.fila.ordem.values().filter(|(c, p)| p.pronto && r.enviados.get(c) != Some(&p.ts));
            let lote: Vec<_> = prontos.take(r.max_mudancas).map(|x| x.0.clone()).collect();
            if !lote.is_empty() || r.mais {
                break lote;
            }
            // Servidor que não diz o que recusa: o que foi enviado e não voltou foi recusado.
            let mut mudadas = Mudadas::new();
            for (c, ts) in r.por_confirmar {
                self.recusar(&c, ts, None, &mut mudadas, &mut e);
            }
            self.ver(mudadas, &mut e);
            return (None, e);
        };
        r.desde = self.cursor;
        let mut s = format!("{{\"desde\":{},\"eco\":false,\"mudancas\":[", self.cursor);
        for c in lote {
            let p = self.fila.ver(&c).expect("está na fila");
            let valor = if p.notas.is_some() { self.efetivo(&c) } else { p.valor.clone() };
            let ini = s.len();
            let _ = write!(
                s,
                "{}{{\"colecao\":\"{}\",\"id\":\"{}\",\"ts\":{},\"apagado\":{}",
                if r.em_voo.is_empty() { "" } else { "," },
                c.colecao.cod(),
                c.id,
                p.ts,
                valor.is_none()
            );
            if let Some(v) = &valor {
                s.push_str(",\"dados\":");
                s.push_str(&v.json());
            }
            s.push('}');
            if s.len() > r.max_bytes && !r.em_voo.is_empty() {
                s.truncate(ini); // fica para o pedido seguinte
                break;
            }
            r.em_voo.push((c, Envio { ts: p.ts, valor }));
        }
        s.push_str("]}");
        self.ronda = Some(r);
        (Some(s), e)
    }

    /// Resposta ao último pedido; None se não se perceber.
    pub fn resposta(&mut self, agora: i64, texto: &str) -> Option<Efeitos> {
        let resp = Resposta::ler(texto)?;
        let mut e = Efeitos::default();
        let Some(mut r) = self.ronda.take() else { return Some(e) };
        let mut em_voo: HashMap<Chave, Envio> = std::mem::take(&mut r.em_voo).into_iter().collect();
        let enviou = !em_voo.is_empty();
        for (c, x) in &em_voo {
            r.enviados.insert(c.clone(), x.ts);
            if resp.rejeitadas.is_none() {
                r.por_confirmar.insert(c.clone(), x.ts);
            }
        }
        let mut mudadas = Mudadas::new();
        for (c, ts) in resp.confirmadas {
            if let Some(x) = em_voo.remove(&c).filter(|x| x.ts == ts) {
                let doc = Base { ts, apagado: x.valor.is_none(), valor: x.valor, bruto: None };
                self.receber(agora, Remota { chave: c, doc }, &mut mudadas);
            }
        }
        for m in resp.mudancas {
            if r.por_confirmar.get(&m.chave) == Some(&m.doc.ts) {
                r.por_confirmar.remove(&m.chave);
            }
            self.receber(agora, m, &mut mudadas);
        }
        for c in resp.rejeitadas.into_iter().flatten() {
            if let Some(x) = em_voo.get(&c) {
                self.recusar(&c, x.ts, None, &mut mudadas, &mut e);
            }
        }
        self.cursor = self.cursor.max(resp.seq);
        r.mais = resp.mais;
        if resp.seq < r.desde {
            // O servidor tem menos do que já se recebeu (cópia reposta): recomeça do zero e manda tudo.
            self.cursor = resp.seq;
        } else if enviou && resp.aplicadas > 0 && resp.seq <= r.desde {
            // Gravou, mas o contador não passou do nosso: andou para trás. Receber tudo de novo.
            self.cursor = 0;
            r.mais = true;
        }
        self.cursor_sujo = true;
        self.ronda = Some(r);
        self.ver(mudadas, &mut e);
        e.gravar = true;
        Some(e)
    }

    /// O servidor recusou o pedido inteiro (400/413): parte-se ao meio até isolar o documento culpado, que sai da fila.
    /// None se não havia nada no pedido para recusar.
    pub fn pedido_recusado(&mut self, motivo: &str) -> Option<Efeitos> {
        let r = self.ronda.as_mut().filter(|r| !r.em_voo.is_empty())?;
        let mut lote: Vec<_> = std::mem::take(&mut r.em_voo).into_iter().map(|(c, x)| (c, x.ts)).collect();
        let mut e = Efeitos::default();
        if lote.len() > 1 {
            let fim = lote.split_off(lote.len() / 2);
            r.metades.push(fim);
            r.metades.push(lote);
        } else {
            let (c, ts) = &lote[0];
            let mut mudadas = Mudadas::new();
            self.recusar(c, *ts, Some(motivo), &mut mudadas, &mut e);
            self.ver(mudadas, &mut e);
            e.gravar = true;
        }
        Some(e)
    }

    /// Evento do canal ao vivo.
    pub fn evento(&mut self, agora: i64, texto: &str) -> (Aviso, Efeitos) {
        let mut e = Efeitos::default();
        let Some(ev) = Evento::ler(texto) else { return (Aviso::Sincronizar, e) };
        if ev.seq <= self.cursor {
            return (Aviso::Nada, e);
        }
        if ev.proprio && self.ronda.is_some() {
            return (Aviso::Nada, e); // a resposta ao pedido em curso já traz isto
        }
        match ev.mudancas {
            Some((desde, l)) if desde <= self.cursor => {
                let mut mudadas = Mudadas::new();
                l.into_iter().for_each(|m| self.receber(agora, m, &mut mudadas));
                self.cursor = ev.seq;
                self.cursor_sujo = true;
                self.ver(mudadas, &mut e);
                e.gravar = true;
                (Aviso::Aplicado, e)
            }
            _ => (Aviso::Sincronizar, e),
        }
    }

    /// Um documento gravado no servidor: entra na base e resolve o que houver na fila.
    fn receber(&mut self, agora: i64, m: Remota, mudadas: &mut Mudadas) {
        let (c, doc) = (m.chave, m.doc);
        let antes = self.base.insert(c.clone(), doc.clone());
        if let Some(p) = self.fila.ver(&c).filter(|p| p.ts <= doc.ts) {
            self.fila_suja = true;
            let restantes = p.notas.as_ref().map(|ed| notas_por_enviar(ed, antes.as_ref(), &doc)).unwrap_or_default();
            if restantes.is_empty() {
                self.fila.tirar(&c);
            } else {
                let ts = self.proximo_ts(agora, [&c]);
                let p = self.fila.mudar(&c).expect("está na fila");
                p.ts = ts;
                p.notas = Some(restantes);
            }
        }
        // Treino terminado noutro telemóvel: o que estava aqui em curso com o mesmo id deixa de existir.
        if c.colecao == Colecao::Treinos && !doc.apagado {
            let a = Chave::ativo();
            if matches!(self.fila.ver(&a), Some(Pendente { valor: Some(Valor::Treino(t)), .. }) if t.id == c.id) {
                self.fila.tirar(&a);
                self.fila_suja = true;
                mudadas.insert((a.colecao, a.id));
            }
        }
        mudadas.insert((c.colecao, c.id.clone()));
        self.diario.push((c, doc));
    }

    fn recusar(&mut self, c: &Chave, ts: i64, motivo: Option<&str>, mudadas: &mut Mudadas, e: &mut Efeitos) {
        if self.fila.ver(c).is_none_or(|p| p.ts != ts) {
            return; // mudou entretanto
        }
        self.fila.tirar(c);
        self.fila_suja = true;
        e.gravar = true;
        mudadas.insert((c.colecao, c.id.clone()));
        if c.colecao != Colecao::Estado {
            e.recusadas.push(motivo.map(str::to_owned));
        }
    }

    // ---------- gravar no telemóvel ----------

    fn recolher(&mut self, compactar: bool) -> Option<Gravacao> {
        let base = !self.diario.is_empty() || self.cursor_sujo || self.reescrever;
        let compactar = base && (compactar || self.reescrever || self.diario.len() > MAX_DIARIO);
        let diario = std::mem::take(&mut self.diario);
        let g = Gravacao {
            docs: base.then(|| if compactar { self.base.iter().map(|(c, b)| (c.clone(), b.clone())).collect() } else { diario }),
            compactar,
            cursor: self.cursor,
            pendentes: self.fila_suja.then(|| {
                let por = |(c, p): &(Chave, Pendente)| PorEnviar {
                    chave: c.clone(),
                    ts: p.ts,
                    apagado: p.apagado,
                    dados: p.valor.as_ref().map(Valor::json),
                    notas: p.notas.clone(),
                };
                self.fila.ordem.values().map(por).collect()
            }),
        };
        (self.fila_suja, self.cursor_sujo, self.reescrever) = (false, false, false);
        (g.docs.is_some() || g.pendentes.is_some()).then_some(g)
    }
}

/// Junção a três das notas fixas: o que o servidor mudou (em relação à base anterior) ou já tem igual ao nosso sai da
/// fila; o resto fica, para reenviar.
fn notas_por_enviar(ed: &Edicoes, antes: Option<&Base>, doc: &Base) -> Edicoes {
    fn ver<'a>(b: Option<&'a Base>, k: &str) -> Option<&'a String> {
        match &b?.valor {
            Some(Valor::Notas(n)) => n.get(k),
            _ => None,
        }
    }
    ed.iter()
        .filter(|(k, v)| {
            let novo = ver(Some(doc), k);
            novo == ver(antes, k) && novo != v.as_ref()
        })
        .map(|(k, v)| (k.clone(), v.clone()))
        .collect()
}

struct Gravacao {
    docs: Option<Vec<(Chave, Base)>>,
    compactar: bool,
    cursor: i64,
    pendentes: Option<Vec<PorEnviar>>,
}

pub fn trinco<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// Grava o que houver por gravar: primeiro a base, depois a fila, para um corte a meio nunca perder alterações locais.
/// O motor só fica preso enquanto se tira o retrato, não durante a escrita.
pub fn gravar(motor: &Mutex<Motor>, a: &mut Armazem) -> Result<(), String> {
    let Some(g) = trinco(motor).recolher(a.precisa_compactar()) else { return Ok(()) };
    let base = g.docs.map_or(Ok(()), |d| if g.compactar { a.reescrever(&d, g.cursor) } else { a.acrescentar(&d, g.cursor) });
    base.and_then(|()| g.pendentes.map_or(Ok(()), |p| a.gravar_pendentes(&p))).map_err(|e| {
        // Na próxima vai tudo de novo.
        let mut m = trinco(motor);
        m.reescrever = true;
        m.fila_suja = true;
        e.to_string()
    })
}
