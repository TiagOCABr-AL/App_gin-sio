//! Regras das rotinas: ordem, editor, exemplos, criar a partir de um treino e atualizar ao terminar.

use std::collections::HashMap;

use super::NovoId;
use crate::biblioteca::{Catalogo, ROTINAS_EXEMPLO};
use crate::modelo::{ExRotina, ExTreino, Rotina, Treino};
use crate::num::{js, ler};
use crate::texto::chave;

/// Posições por `ordem`, depois por nome.
pub fn ordenar(l: &[(i32, String)]) -> Vec<i32> {
    let mut v: Vec<_> = l.iter().enumerate().map(|(i, (o, n))| (*o, chave(n), i as i32)).collect();
    v.sort();
    v.into_iter().map(|x| x.2).collect()
}

pub fn proxima_ordem(ordens: impl Iterator<Item = i32>) -> i32 {
    ordens.fold(-1, i32::max) + 1
}

/// Só as rotinas cuja `ordem` muda: (posição na lista, ordem nova).
pub fn reordenar(rotinas: &[(String, i32)], ids: &[&str]) -> Vec<(i32, i32)> {
    let mapa: HashMap<&str, usize> = rotinas.iter().enumerate().map(|(i, r)| (r.0.as_str(), i)).collect();
    ids.iter()
        .enumerate()
        .filter_map(|(k, id)| mapa.get(id).map(|i| (*i, k as i32)))
        .filter(|(i, k)| rotinas[*i].1 != *k)
        .map(|(i, k)| (i as i32, k))
        .collect()
}

/// Troca com a vizinha (`d` = -1 ou +1).
pub fn mover(rotinas: &[(String, i32)], id: &str, d: i32) -> Vec<(i32, i32)> {
    let mut ids: Vec<&str> = rotinas.iter().map(|r| r.0.as_str()).collect();
    let Some(k) = ids.iter().position(|x| *x == id) else { return Vec::new() };
    let j = k as i32 + d;
    if !(0..ids.len() as i32).contains(&j) {
        return Vec::new();
    }
    ids.swap(k, j as usize);
    reordenar(rotinas, &ids)
}

pub fn arrastar(rotinas: &[(String, i32)], de: i32, para: i32) -> Vec<(i32, i32)> {
    let n = rotinas.len() as i32;
    if !(0..n).contains(&de) || !(0..n).contains(&para) || de == para {
        return Vec::new();
    }
    let mut ids: Vec<&str> = rotinas.iter().map(|r| r.0.as_str()).collect();
    let x = ids.remove(de as usize);
    ids.insert(para as usize, x);
    reordenar(rotinas, &ids)
}

pub fn exemplos(existentes: i32, novo: NovoId) -> Vec<Rotina> {
    ROTINAS_EXEMPLO
        .iter()
        .zip(existentes..)
        .map(|((nome, exs), ordem)| Rotina {
            id: novo(),
            nome: (*nome).into(),
            notas: "Rotina de exemplo: ajusta à tua vontade.".into(),
            ordem,
            exercicios: exs.iter().map(|(id, n, reps)| ExRotina { ex_id: (*id).into(), series: *n, reps: (*reps).into(), ..Default::default() }).collect(),
        })
        .collect()
}

/// Exercício de rotina a partir do que se fez; `antigo`: mantém o objetivo que já lá estava.
fn do_treino(e: &ExTreino, antigo: Option<&ExRotina>) -> ExRotina {
    let trabalho = e.series.iter().filter(|s| !s.aquec()).count();
    let u = e.series.last();
    let (reps, kg) = match antigo {
        Some(o) => (o.reps.clone(), o.kg),
        None => (u.and_then(|u| u.reps.or(u.seg)).map_or(String::new(), js), u.and_then(|u| u.kg)),
    };
    ExRotina {
        ex_id: e.ex_id.clone(),
        series: if trabalho > 0 { trabalho } else { e.series.len() } as i32,
        reps,
        kg,
        descanso: e.descanso.unwrap_or(90),
        ss: e.ss.clone().filter(|s| !s.is_empty()),
    }
}

pub fn de_treino(t: &Treino) -> Vec<ExRotina> {
    t.exercicios.iter().map(|e| do_treino(e, None)).collect()
}

/// Exercícios da rotina atualizados com o treino feito: mantém reps e kg que já lá estavam.
pub fn atualizada(r: &Rotina, f: &Treino) -> Vec<ExRotina> {
    f.exercicios
        .iter()
        .map(|e| match r.exercicios.iter().find(|x| x.ex_id == e.ex_id) {
            Some(o) => do_treino(e, Some(o)),
            None => ExRotina { kg: None, ..do_treino(e, None) },
        })
        .collect()
}

/// O treino tem exercícios, nº de séries ou supersets diferentes dos da rotina.
pub fn estrutura_mudou(r: &Rotina, f: &Treino) -> bool {
    let tem = |s: &Option<String>| s.as_deref().is_some_and(|s| !s.is_empty());
    !r.exercicios
        .iter()
        .map(|e| (e.ex_id.as_str(), e.series, tem(&e.ss)))
        .eq(f.exercicios.iter().map(|e| (e.ex_id.as_str(), e.series.len() as i32, tem(&e.ss))))
}

/// Campo "Séries": inteiro de 1 a 20.
pub fn ler_series(t: &str) -> i32 {
    ler(t).filter(|v| *v != 0.0).unwrap_or(1.0).clamp(1.0, 20.0) as i32
}

/// `"5 exercícios · Peito, Costas, Ombros…"`
pub fn meta(ids: &[String], c: &Catalogo) -> String {
    if ids.is_empty() {
        return "Sem exercícios".into();
    }
    let mut g: Vec<String> = Vec::new();
    for x in ids.iter().map(|id| c.ex(id)) {
        if !x.grupo.is_empty() && !g.contains(&x.grupo) {
            g.push(x.grupo.clone());
        }
    }
    let mut s = format!("{} {}", ids.len(), if ids.len() == 1 { "exercício" } else { "exercícios" });
    if !g.is_empty() {
        s += " · ";
        s += &g[..g.len().min(3)].join(", ");
        if g.len() > 3 {
            s.push('…');
        }
    }
    s
}
