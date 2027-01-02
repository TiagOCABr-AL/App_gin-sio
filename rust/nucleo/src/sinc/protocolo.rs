//! O que chega do servidor: respostas de `/api/sync` e eventos de `/api/eventos`. Entradas inválidas são ignoradas.

use std::collections::BTreeMap;

use serde_json::Value;
use serde_json::value::RawValue;

use super::documentos::{Base, Chave, Colecao};
use crate::io::copias::id_valido;
use crate::modelo::DeJson;

/// Objeto JSON com os valores por ler (os documentos só se leem uma vez, já para o modelo certo).
pub struct Campos<'a>(BTreeMap<String, &'a RawValue>);

impl<'a> Campos<'a> {
    pub fn ler(t: &'a str) -> Option<Campos<'a>> {
        serde_json::from_str(t).ok().map(Campos)
    }
    /// O JSON do campo; None se faltar ou for null.
    pub fn bruto(&self, k: &str) -> Option<&'a str> {
        self.0.get(k).map(|v| v.get()).filter(|t| *t != "null")
    }
    fn valor(&self, k: &str) -> Option<Value> {
        serde_json::from_str(self.bruto(k)?).ok()
    }
    pub fn numero(&self, k: &str) -> Option<i64> {
        i64::de_json(&self.valor(k)?)
    }
    /// Aceita também 1/0.
    pub fn sim(&self, k: &str) -> bool {
        self.valor(k).is_some_and(|v| bool::de_json(&v).unwrap_or_else(|| i64::de_json(&v).is_some_and(|n| n != 0)))
    }
    pub fn texto(&self, k: &str) -> Option<String> {
        match self.valor(k)? {
            Value::String(s) => Some(s),
            _ => None,
        }
    }
    pub fn objeto(&self, k: &str) -> Option<&'a str> {
        self.bruto(k).filter(|t| t.starts_with('{'))
    }
    pub fn lista(&self, k: &str) -> Option<Vec<Campos<'a>>> {
        let l: Vec<&RawValue> = serde_json::from_str(self.bruto(k)?).ok()?;
        Some(l.into_iter().filter_map(|v| Campos::ler(v.get())).collect())
    }
    pub fn chave(&self, colecao: &str, id: &str) -> Option<Chave> {
        let c = Chave { colecao: Colecao::de(&self.texto(colecao)?)?, id: self.texto(id)? };
        id_valido(&c.id).then_some(c)
    }
    fn mudancas(&self) -> Option<Vec<Remota>> {
        Some(self.lista("mudancas")?.iter().filter_map(Remota::ler).collect())
    }
}

/// Um documento gravado no servidor.
pub struct Remota {
    pub chave: Chave,
    pub doc: Base,
}
impl Remota {
    fn ler(o: &Campos) -> Option<Remota> {
        let chave = o.chave("colecao", "id")?;
        let doc = Base::ler(&chave, o.numero("ts")?, o.objeto("dados").filter(|_| !o.sim("apagado")));
        Some(Remota { chave, doc })
    }
}

pub struct Resposta {
    pub seq: i64,
    pub aplicadas: i64,
    pub mais: bool,
    pub mudancas: Vec<Remota>,
    /// O que enviámos e ficou gravado (chave e `ts`); só os servidores novos respondem assim, os outros devolvem eco.
    pub confirmadas: Vec<(Chave, i64)>,
    /// None: o servidor não diz o que recusou (deduz-se pelo eco que falta).
    pub rejeitadas: Option<Vec<Chave>>,
}
impl Resposta {
    /// None se nem sequer for um objeto com `seq`.
    pub fn ler(t: &str) -> Option<Resposta> {
        let o = Campos::ler(t)?;
        Some(Resposta {
            seq: o.numero("seq")?,
            aplicadas: o.numero("aplicadas").unwrap_or(0),
            mais: o.sim("mais"),
            mudancas: o.mudancas().unwrap_or_default(),
            confirmadas: o.lista("confirmadas").unwrap_or_default().iter().filter_map(|c| Some((c.chave("colecao", "id")?, c.numero("ts")?))).collect(),
            rejeitadas: o.lista("rejeitadas").map(|l| l.iter().filter_map(|c| c.chave("colecao", "id")).collect()),
        })
    }
}

pub struct Evento {
    pub seq: i64,
    /// Contador antes desta mudança e o que mudou desde aí.
    pub mudancas: Option<(i64, Vec<Remota>)>,
    /// Foi este dispositivo que gravou.
    pub proprio: bool,
}
impl Evento {
    pub fn ler(t: &str) -> Option<Evento> {
        let o = Campos::ler(t)?;
        Some(Evento { seq: o.numero("seq")?, mudancas: o.numero("desde").zip(o.mudancas()), proprio: o.sim("proprio") })
    }
}

#[cfg(test)]
mod testes {
    use super::*;

    #[test]
    fn respostas_estranhas() {
        assert!(Resposta::ler("lixo").is_none() && Resposta::ler("[1]").is_none() && Resposta::ler(r#"{"mais":true}"#).is_none());
        let r = Resposta::ler(
            r#"{"seq":3.0,"mais":1,"mudancas":[1,"x",null,{"colecao":"treinos"},{"colecao":"nada","id":"a","ts":1},{"colecao":"treinos","id":"../x","ts":1},
            {"colecao":"treinos","id":"b","ts":"7","apagado":1,"dados":{"nome":"z"}},{"colecao":"treinos","id":"c","ts":8,"dados":{"inicio":5}}]}"#,
        )
        .unwrap();
        assert!(r.seq == 3 && r.mais && r.rejeitadas.is_none() && r.confirmadas.is_empty());
        let l: Vec<_> = r.mudancas.iter().map(|m| (m.chave.id.as_str(), m.doc.ts, m.doc.apagado)).collect();
        assert_eq!(l, [("b", 7, true), ("c", 8, false)]);
    }

    #[test]
    fn eventos() {
        let e = Evento::ler(r#"{"seq": 12}"#).unwrap();
        assert!(e.seq == 12 && e.mudancas.is_none() && !e.proprio);
        let e = Evento::ler(r#"{"seq":5,"desde":4,"mudancas":[{"colecao":"rotinas","id":"r","ts":1,"seq":5,"apagado":false,"dados":{"nome":"n"}}]}"#).unwrap();
        assert!(e.mudancas.is_some_and(|(d, m)| d == 4 && m.len() == 1));
        assert!(Evento::ler(r#"{"seq":5,"desde":4,"proprio":true}"#).unwrap().proprio);
        assert!(Evento::ler("lixo").is_none() && Evento::ler(r#"{"x":1}"#).is_none());
    }
}
