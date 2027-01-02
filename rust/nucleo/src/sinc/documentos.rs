//! Documentos sincronizados: coleções, identificação e conversão entre o JSON do servidor e os modelos.

use std::sync::Arc;

use serde_json::Value;

use crate::codec::{Bin, Leitor};
use crate::io::copias::{id_valido, notas_json};
use crate::modelo::{DeJson, Definicoes, Exercicio, Medida, Notas, Obj, ParaJson, Rotina, Treino, enumerado, ler_doc, para_json};
use crate::texto::aparar;

enumerado! {
    Colecao { Rotinas "rotinas", Treinos "treinos", Exercicios "exercicios", Medidas "medidas", Definicoes "definicoes", Estado "estado" }
}
impl Colecao {
    pub fn de(t: &str) -> Option<Colecao> {
        Self::TODOS.iter().copied().find(|c| c.cod() == t)
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct Chave {
    pub colecao: Colecao,
    pub id: String,
}
impl Chave {
    pub fn nova(colecao: Colecao, id: &str) -> Chave {
        Chave { colecao, id: id.into() }
    }
    /// Definições da app (`definicoes/geral`).
    pub fn geral() -> Chave {
        Self::nova(Colecao::Definicoes, "geral")
    }
    /// Notas fixas por exercício (`definicoes/notas-ex`).
    pub fn notas() -> Chave {
        Self::nova(Colecao::Definicoes, "notas-ex")
    }
    /// Treino em curso (`estado/ativo`).
    pub fn ativo() -> Chave {
        Self::nova(Colecao::Estado, "ativo")
    }
}

#[derive(Clone, Debug, PartialEq)]
pub enum Valor {
    Rotina(Arc<Rotina>),
    Treino(Arc<Treino>),
    Exercicio(Arc<Exercicio>),
    Medida(Arc<Medida>),
    Definicoes(Arc<Definicoes>),
    Notas(Arc<Notas>),
}

impl Valor {
    /// None: ilegível, ou um documento que esta versão da app não conhece.
    pub fn ler(c: &Chave, dados: &str) -> Option<Valor> {
        fn doc<T: DeJson>(v: &Value) -> Option<Arc<T>> {
            T::de_json(v).or_else(|| ler_doc(v.as_object()?)).map(Arc::new)
        }
        let mut v: Value = serde_json::from_str(dados).ok()?;
        let o = v.as_object_mut()?;
        if !matches!(c.colecao, Colecao::Definicoes | Colecao::Estado) {
            o.insert("id".into(), c.id.clone().into());
        }
        Some(match c.colecao {
            Colecao::Rotinas => Valor::Rotina(doc(&v)?),
            Colecao::Treinos => Valor::Treino(doc(&v)?),
            Colecao::Exercicios => Valor::Exercicio(doc(&v)?),
            Colecao::Medidas => Valor::Medida(doc(&v)?),
            Colecao::Definicoes if c.id == "geral" => Valor::Definicoes(doc(&v)?),
            Colecao::Definicoes if c.id == "notas-ex" => Valor::Notas(Arc::new(o.get("notas").and_then(Value::as_object).map(notas).unwrap_or_default())),
            Colecao::Estado if c.id == "ativo" => Valor::Treino(doc::<Treino>(&v).filter(|t| id_valido(&t.id))?),
            _ => return None,
        })
    }

    pub fn json(&self) -> String {
        match self {
            Valor::Rotina(x) => para_json(&**x),
            Valor::Treino(x) => para_json(&**x),
            Valor::Exercicio(x) => para_json(&**x),
            Valor::Medida(x) => para_json(&**x),
            Valor::Definicoes(x) => format!("{{\"id\":\"geral\",{}", &para_json(&**x)[1..]),
            Valor::Notas(x) => {
                let mut s = String::from("{\"id\":\"notas-ex\",\"notas\":");
                notas_json(x, &mut s);
                s.push('}');
                s
            }
        }
    }
}

/// Só pares texto → texto não vazio.
fn notas(m: &Obj) -> Notas {
    m.iter().filter_map(|(k, v)| v.as_str().filter(|v| !aparar(v).is_empty()).map(|v| (k.clone(), v.to_owned()))).collect()
}

/// Último estado de um documento confirmado pelo servidor.
#[derive(Clone, Debug)]
pub struct Base {
    pub ts: i64,
    pub apagado: bool,
    pub valor: Option<Valor>,
    /// JSON original, só quando não se conseguiu ler (não se perde ao gravar).
    pub bruto: Option<Arc<str>>,
}
impl Base {
    pub fn ler(c: &Chave, ts: i64, dados: Option<&str>) -> Base {
        let valor = dados.and_then(|d| Valor::ler(c, d));
        let bruto = dados.filter(|_| valor.is_none()).map(Arc::from);
        Base { ts, apagado: dados.is_none(), valor, bruto }
    }
    pub fn json(&self) -> Option<String> {
        self.valor.as_ref().map(Valor::json).or_else(|| self.bruto.as_deref().map(str::to_owned))
    }
}
