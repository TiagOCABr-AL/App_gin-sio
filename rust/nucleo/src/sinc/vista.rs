//! Listas ordenadas que a app mostra, mudadas documento a documento. O Kotlin repete os mesmos passos na lista dele.

use std::cmp::Reverse;
use std::collections::HashMap;
use std::sync::Arc;

use crate::modelo::{Exercicio, Medida, Rotina, Treino};
use crate::texto::{Chave, chave_sem_caixa};

/// Acima disto, mandar a lista toda é mais barato do que os passos.
const MAX_PASSOS: usize = 32;

pub trait Ordenado {
    /// Inclui o id: não há dois iguais.
    type Ordem: Ord;
    fn ordem(&self) -> Self::Ordem;
}
impl Ordenado for Rotina {
    type Ordem = (i32, Chave, String);
    fn ordem(&self) -> Self::Ordem {
        (self.ordem, chave_sem_caixa(&self.nome), self.id.clone())
    }
}
/// Mais recentes primeiro.
impl Ordenado for Treino {
    type Ordem = (Reverse<i64>, String);
    fn ordem(&self) -> Self::Ordem {
        (Reverse(self.inicio), self.id.clone())
    }
}
impl Ordenado for Exercicio {
    type Ordem = (Chave, String);
    fn ordem(&self) -> Self::Ordem {
        (chave_sem_caixa(&self.nome), self.id.clone())
    }
}
impl Ordenado for Medida {
    type Ordem = (i64, String);
    fn ordem(&self) -> Self::Ordem {
        (self.data, self.id.clone())
    }
}

pub enum Passo<T> {
    Tirar(usize),
    Por(usize, Arc<T>),
}

#[derive(Default)]
pub enum Mudanca<T> {
    #[default]
    Nada,
    /// A lista nova completa.
    Lista(Vec<Arc<T>>),
    /// Aplicar por ordem à lista anterior.
    Passos(Vec<Passo<T>>),
}

pub struct Vista<T: Ordenado> {
    mapa: HashMap<String, Arc<T>>,
    lista: Vec<(T::Ordem, Arc<T>)>,
}
impl<T: Ordenado> Default for Vista<T> {
    fn default() -> Self {
        Vista { mapa: HashMap::new(), lista: Vec::new() }
    }
}

impl<T: Ordenado + PartialEq> Vista<T> {
    pub fn tem(&self, id: &str) -> bool {
        self.mapa.contains_key(id)
    }

    /// `m`: novo valor de cada documento, ou None para o tirar.
    pub fn aplicar(&mut self, m: Vec<(String, Option<Arc<T>>)>) -> Mudanca<T> {
        let mut reais = Vec::new();
        for (id, novo) in m {
            if self.mapa.get(&id) == novo.as_ref() {
                continue;
            }
            let antigo = match &novo {
                Some(n) => self.mapa.insert(id, n.clone()),
                None => self.mapa.remove(&id),
            };
            reais.push((antigo, novo));
        }
        if reais.is_empty() {
            return Mudanca::Nada;
        }
        if reais.len() > MAX_PASSOS || self.lista.is_empty() {
            self.lista = self.mapa.values().map(|v| (v.ordem(), v.clone())).collect();
            self.lista.sort_unstable_by(|a, b| a.0.cmp(&b.0));
            return Mudanca::Lista(self.lista.iter().map(|x| x.1.clone()).collect());
        }
        let mut passos = Vec::with_capacity(reais.len() * 2);
        for (antigo, novo) in reais {
            if let Some(a) = antigo {
                let i = self.procurar(&a.ordem()).expect("estava na lista");
                self.lista.remove(i);
                passos.push(Passo::Tirar(i));
            }
            if let Some(n) = novo {
                let o = n.ordem();
                let i = self.procurar(&o).unwrap_or_else(|i| i);
                self.lista.insert(i, (o, n.clone()));
                passos.push(Passo::Por(i, n));
            }
        }
        Mudanca::Passos(passos)
    }

    fn procurar(&self, o: &T::Ordem) -> Result<usize, usize> {
        self.lista.binary_search_by(|x| x.0.cmp(o))
    }
}
