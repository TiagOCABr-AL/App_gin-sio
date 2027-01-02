//! Índices do histórico e o que depende deles: volume, último treino, recordes.

use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use super::{maximo, textos};
use crate::biblioteca::Catalogo;
use crate::datas::DIA_MS;
use crate::modelo::{Definicoes, ExTreino, Exercicio, Medida, Serie, TipoEx, Treino};
use crate::num::nz;

/// Um treino que contém o exercício: posição do treino e as das ocorrências nele.
struct Entrada {
    treino: u32,
    exs: Vec<u32>,
}

/// Melhor valor de cada treino com o exercício e o máximo daí para trás no tempo.
struct Melhores {
    valores: Vec<f64>,
    sufixo: Vec<f64>,
}

pub struct Analise {
    /// Pela ordem em que foram dados.
    pub treinos: Vec<Arc<Treino>>,
    /// Posições em `treinos`, por início descendente (ordem estável).
    pub ordem: Vec<u32>,
    pub catalogo: Arc<Catalogo>,
    pub def: Definicoes,
    por_ex: HashMap<String, Vec<Entrada>>,
    /// (data, peso) por data ascendente.
    pesos: Vec<(i64, f64)>,
    melhores: Mutex<HashMap<(String, TipoEx), Arc<Melhores>>>,
}

pub struct RecordeVivo {
    pub nome: String,
    pub serie: String,
    pub rm: f64,
    pub antes: f64,
    pub tipo: TipoEx,
}

impl Analise {
    pub fn nova(treinos: Vec<Arc<Treino>>, medidas: &[Medida], def: Definicoes, catalogo: Arc<Catalogo>) -> Self {
        let mut ordem: Vec<u32> = (0..treinos.len() as u32).collect();
        ordem.sort_by_key(|i| std::cmp::Reverse(treinos[*i as usize].inicio));
        let mut por_ex: HashMap<String, Vec<Entrada>> = HashMap::new();
        for &ti in &ordem {
            for (i, e) in treinos[ti as usize].exercicios.iter().enumerate() {
                if !por_ex.contains_key(&e.ex_id) {
                    por_ex.insert(e.ex_id.clone(), Vec::new());
                }
                let l = por_ex.get_mut(&e.ex_id).expect("acabado de criar");
                match l.last_mut() {
                    Some(u) if u.treino == ti => u.exs.push(i as u32),
                    _ => l.push(Entrada { treino: ti, exs: vec![i as u32] }),
                }
            }
        }
        let mut pesos: Vec<(i64, f64)> = medidas.iter().filter_map(|m| nz(m.peso).map(|p| (m.data, p))).collect();
        pesos.sort_by_key(|p| p.0);
        Analise { treinos, ordem, catalogo, def, por_ex, pesos, melhores: Mutex::default() }
    }

    pub fn ex(&self, id: &str) -> Arc<Exercicio> {
        self.catalogo.ex(id)
    }

    fn lista(&self, ex_id: &str) -> &[Entrada] {
        self.por_ex.get(ex_id).map_or(&[], Vec::as_slice)
    }

    fn treino(&self, e: &Entrada) -> &Treino {
        &self.treinos[e.treino as usize]
    }

    fn series<'a>(&'a self, en: &'a Entrada) -> impl Iterator<Item = &'a Serie> {
        en.exs.iter().flat_map(|i| &self.treino(en).exercicios[*i as usize].series)
    }

    /// Último peso registado até 24 h depois de `ms`, ou o primeiro de todos.
    pub fn peso_em(&self, ms: i64) -> Option<f64> {
        let n = self.pesos.partition_point(|p| p.0 <= ms.saturating_add(DIA_MS));
        self.pesos.get(n.saturating_sub(1)).map(|p| p.1)
    }

    /// (volume das séries que não são aquecimento, nº de séries). `so_feitas`: só as marcadas (resumo ao vivo).
    pub fn estat(&self, t: &Treino, so_feitas: bool) -> (f64, i32) {
        let peso = self.peso_em(t.inicio);
        let (mut v, mut n) = (0.0, 0);
        for e in &t.exercicios {
            let x = self.ex(&e.ex_id);
            for s in e.series.iter().filter(|s| !so_feitas || s.marcada()) {
                n += 1;
                if !s.aquec() {
                    v += textos::vol_total(&x, s, peso);
                }
            }
        }
        (v, n)
    }

    /// Primeira posição (lista descendente) de um treino com `inicio < antes_de`.
    fn desde(&self, l: &[Entrada], antes_de: i64) -> usize {
        l.partition_point(|e| self.treino(e).inicio >= antes_de)
    }

    /// Onde está o exercício no treino guardado mais recente com `inicio < antes_de`: (treino, exercício).
    /// Conta a primeira ocorrência; salta o treino se ela não tem séries.
    pub fn ultimo(&self, ex_id: &str, antes_de: i64, sem_id: Option<&str>) -> Option<(u32, u32)> {
        let l = self.lista(ex_id);
        l[self.desde(l, antes_de)..]
            .iter()
            .filter(|e| sem_id != Some(self.treino(e).id.as_str()))
            .map(|e| (e.treino, e.exs[0]))
            .find(|(t, e)| !self.ocorrencia(*t, *e).series.is_empty())
    }

    pub fn ocorrencia(&self, treino: u32, ex: u32) -> &ExTreino {
        &self.treinos[treino as usize].exercicios[ex as usize]
    }

    pub fn ultimo_ex(&self, ex_id: &str, antes_de: i64, sem_id: Option<&str>) -> Option<&ExTreino> {
        self.ultimo(ex_id, antes_de, sem_id).map(|(t, e)| self.ocorrencia(t, e))
    }

    pub fn ja_feito(&self, ex_id: &str, antes_de: i64, sem_id: Option<&str>) -> bool {
        let l = self.lista(ex_id);
        l[self.desde(l, antes_de)..].iter().any(|e| sem_id != Some(self.treino(e).id.as_str()))
    }

    /// As `n` sessões mais recentes com séries que não são aquecimento.
    pub fn sessoes_recentes(&self, ex_id: &str, sem_id: Option<&str>, n: usize) -> Vec<Vec<&Serie>> {
        self.lista(ex_id)
            .iter()
            .filter(|e| sem_id != Some(self.treino(e).id.as_str()))
            .map(|e| self.series(e).filter(|s| !s.aquec()).collect::<Vec<_>>())
            .filter(|v| !v.is_empty())
            .take(n)
            .collect()
    }

    /// Todas as ocorrências do exercício: (treino, exercício), por início descendente.
    pub fn ocorrencias(&self, ex_id: &str) -> Vec<(u32, u32)> {
        self.lista(ex_id).iter().flat_map(|e| e.exs.iter().map(|i| (e.treino, *i))).collect()
    }

    /// Cada treino com o exercício e as séries dele (todos os blocos).
    pub fn sessoes(&self, ex_id: &str) -> Vec<(u32, Vec<Serie>)> {
        self.lista(ex_id).iter().map(|e| (e.treino, self.series(e).cloned().collect())).collect()
    }

    fn melhores(&self, ex_id: &str, tipo: TipoEx, l: &[Entrada]) -> Arc<Melhores> {
        let mut c = self.melhores.lock().unwrap_or_else(|e| e.into_inner());
        let chave = (ex_id.to_owned(), tipo);
        if let Some(m) = c.get(&chave) {
            return m.clone();
        }
        let valores: Vec<f64> =
            l.iter().map(|e| maximo(self.series(e).filter(|s| s.feita() && !s.aquec()).map(|s| textos::principal(tipo, s)))).collect();
        let mut sufixo = valores.clone();
        for k in (0..sufixo.len().saturating_sub(1)).rev() {
            sufixo[k] = sufixo[k].max(sufixo[k + 1]);
        }
        let m = Arc::new(Melhores { valores, sufixo });
        c.insert(chave, m.clone());
        m
    }

    /// Melhor valor do exercício nas séries feitas dos treinos anteriores a `antes_de`; 0 se nenhum.
    pub fn melhor_antes(&self, ex_id: &str, tipo: TipoEx, antes_de: i64, sem_id: Option<&str>) -> f64 {
        let l = self.lista(ex_id);
        let k0 = self.desde(l, antes_de);
        if k0 >= l.len() {
            return 0.0;
        }
        let m = self.melhores(ex_id, tipo, l);
        let proprio = |e: &Entrada| sem_id == Some(self.treino(e).id.as_str());
        if l[k0..].iter().any(proprio) {
            maximo(l.iter().zip(&m.valores).skip(k0).filter(|(e, _)| !proprio(e)).map(|(_, v)| *v))
        } else {
            m.sufixo[k0]
        }
    }

    /// (exercício, série) com recorde neste treino: a melhor série marcada, se bater tudo o que foi feito antes.
    pub fn recordes(&self, t: &Treino) -> Vec<(i32, i32)> {
        let mut out = Vec::new();
        for (i, e) in t.exercicios.iter().enumerate() {
            let tipo = self.ex(&e.ex_id).tipo;
            let (mut melhor, mut idx) = (0.0, None);
            for (j, s) in e.series.iter().enumerate().filter(|(_, s)| s.marcada() && !s.aquec()) {
                let v = textos::principal(tipo, s);
                if v > melhor {
                    (melhor, idx) = (v, Some(j));
                }
            }
            let Some(j) = idx else { continue };
            let id = Some(t.id.as_str());
            if self.ja_feito(&e.ex_id, t.inicio, id) && melhor > self.melhor_antes(&e.ex_id, tipo, t.inicio, id) {
                out.push((i as i32, j as i32));
            }
        }
        out
    }

    /// A série `j` do exercício `i` acabou de ser marcada: é recorde?
    pub fn recorde_ao_vivo(&self, t: &Treino, i: usize, j: usize) -> Option<RecordeVivo> {
        let e = t.exercicios.get(i)?;
        let s = e.series.get(j)?;
        let x = self.ex(&e.ex_id);
        let v = textos::principal(x.tipo, s);
        let id = Some(t.id.as_str());
        if s.aquec() || v.is_nan() || v <= 0.0 || !self.ja_feito(&e.ex_id, t.inicio, id) {
            return None;
        }
        let hoje = maximo(
            t.exercicios
                .iter()
                .enumerate()
                .filter(|(_, y)| y.ex_id == e.ex_id)
                .flat_map(|(a, y)| y.series.iter().enumerate().map(move |(k, z)| (a, k, z)))
                .filter(|(a, k, z)| z.marcada() && !z.aquec() && !(*a == i && *k == j))
                .map(|(_, _, z)| textos::principal(x.tipo, z)),
        );
        let antes = self.melhor_antes(&e.ex_id, x.tipo, t.inicio, id);
        if v <= antes.max(hoje) {
            return None;
        }
        let kg = x.tipo == TipoEx::Kg;
        Some(RecordeVivo {
            nome: x.nome.clone(),
            serie: textos::de(x.tipo, Some(s)),
            rm: if kg { textos::e1rm(s) } else { 0.0 },
            antes: if kg { antes } else { 0.0 },
            tipo: x.tipo,
        })
    }
}
