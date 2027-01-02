//! Biblioteca de exercícios embutida e catálogo (biblioteca + exercícios criados pela pessoa).

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, LazyLock, OnceLock};

pub use crate::biblioteca_dados::{EQUIPAMENTOS, GRUPOS, HEVY, PCT_CORPORAL, ROTINAS_EXEMPLO};
use crate::biblioteca_dados::EXERCICIOS;
use crate::modelo::{Exercicio, Treino};
use crate::texto::{aparar, chave, sem_acentos};

pub static BIBLIOTECA: LazyLock<Vec<Arc<Exercicio>>> = LazyLock::new(|| {
    EXERCICIOS
        .iter()
        .map(|(id, nome, grupo, equip, tipo)| {
            let slug = &id[2..];
            Arc::new(Exercicio {
                id: (*id).into(),
                nome: (*nome).into(),
                grupo: (*grupo).into(),
                equip: (*equip).into(),
                tipo: *tipo,
                pct_corp: PCT_CORPORAL.iter().find(|(s, _)| *s == slug).map_or(0.0, |(_, v)| *v),
                apagado: false,
            })
        })
        .collect()
});

static HEVY_MAPA: LazyLock<HashMap<&str, &str>> = LazyLock::new(|| HEVY.into_iter().collect());

/// Id na biblioteca de um nome do Hevy.
pub fn id_hevy(titulo: &str) -> Option<String> {
    HEVY_MAPA.get(titulo).map(|s| format!("b-{s}"))
}

/// Exercícios por id. Os próprios sobrepõem-se à biblioteca; os apagados só não aparecem nas listas.
pub struct Catalogo {
    proprios: Vec<Arc<Exercicio>>,
    mapa: HashMap<String, Arc<Exercicio>>,
    /// Posições em biblioteca + próprios, por nome.
    visiveis: OnceLock<(Vec<u32>, HashSet<String>)>,
}

impl Catalogo {
    pub fn novo(proprios: Vec<Arc<Exercicio>>) -> Self {
        let mapa = BIBLIOTECA.iter().chain(&proprios).map(|e| (e.id.clone(), e.clone())).collect();
        Catalogo { proprios, mapa, visiveis: OnceLock::new() }
    }

    pub fn ex(&self, id: &str) -> Arc<Exercicio> {
        self.mapa.get(id).cloned().unwrap_or_else(|| {
            Arc::new(Exercicio { id: id.into(), nome: "Exercício removido".into(), grupo: String::new(), equip: String::new(), ..Default::default() })
        })
    }

    /// Criado pela pessoa (mesmo que já apagado).
    pub fn proprio(&self, id: &str) -> bool {
        self.proprios.iter().any(|e| e.id == id)
    }

    fn em(&self, i: u32) -> &Arc<Exercicio> {
        let i = i as usize;
        BIBLIOTECA.get(i).unwrap_or_else(|| &self.proprios[i - BIBLIOTECA.len()])
    }

    fn lista(&self) -> &(Vec<u32>, HashSet<String>) {
        self.visiveis.get_or_init(|| {
            let mut v: Vec<(crate::texto::Chave, u32)> = (0..(BIBLIOTECA.len() + self.proprios.len()) as u32)
                .filter(|i| !self.em(*i).apagado)
                .map(|i| (chave(&self.em(i).nome), i))
                .collect();
            v.sort_by(|a, b| a.0.cmp(&b.0));
            let ids = v.iter().map(|(_, i)| self.em(*i).id.clone()).collect();
            (v.into_iter().map(|(_, i)| i).collect(), ids)
        })
    }

    /// Exercícios a mostrar, por nome (posições em biblioteca + próprios).
    pub fn visiveis(&self) -> &[u32] {
        &self.lista().0
    }

    pub fn visivel(&self, id: &str) -> bool {
        self.lista().1.contains(id)
    }

    /// Lista do seletor: filtra e põe primeiro os mais usados (`usos`: ids dos 60 treinos mais recentes).
    pub fn pesquisar<'a>(&self, pesquisa: &str, grupo: &str, equip: &str, usos: impl Iterator<Item = &'a str>) -> Vec<u32> {
        let q = sem_acentos(aparar(pesquisa));
        let mut n: HashMap<&str, i32> = HashMap::new();
        for id in usos {
            *n.entry(id).or_default() += 1;
        }
        let mut v: Vec<(i32, u32)> = self
            .visiveis()
            .iter()
            .filter(|i| {
                let x = self.em(**i);
                (grupo.is_empty() || x.grupo == grupo) && (equip.is_empty() || x.equip == equip) && (q.is_empty() || sem_acentos(&x.nome).contains(&q))
            })
            .map(|i| (-n.get(self.em(*i).id.as_str()).copied().unwrap_or(0), *i))
            .collect();
        v.sort_by_key(|(n, _)| *n);
        v.into_iter().map(|(_, i)| i).collect()
    }
}

/// Ids dos exercícios dos 60 primeiros treinos da lista.
pub fn usos<'a>(treinos: impl Iterator<Item = &'a Treino>) -> impl Iterator<Item = &'a str> {
    treinos.take(60).flat_map(|t| t.exercicios.iter().map(|e| e.ex_id.as_str()))
}
