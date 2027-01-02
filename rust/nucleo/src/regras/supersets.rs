//! Supersets: exercícios consecutivos com o mesmo `ss` (em treinos e em rotinas).

use super::NovoId;
use crate::modelo::{ExRotina, ExTreino};

pub trait ComSs {
    fn ss(&self) -> Option<&str>;
    fn por_ss(&mut self, ss: Option<String>);
}
macro_rules! com_ss {
    ($($t:ty),*) => { $(impl ComSs for $t {
        fn ss(&self) -> Option<&str> { self.ss.as_deref().filter(|s| !s.is_empty()) }
        fn por_ss(&mut self, ss: Option<String>) { self.ss = ss; }
    })* };
}
com_ss!(ExTreino, ExRotina);
impl ComSs for Option<String> {
    fn ss(&self) -> Option<&str> {
        self.as_deref().filter(|s| !s.is_empty())
    }
    fn por_ss(&mut self, ss: Option<String>) {
        *self = ss;
    }
}

/// Cada sequência de 2 ou mais seguidos com o mesmo `ss` recebe um id novo; um isolado fica sem superset.
pub fn normalizar<T: ComSs>(l: &mut [T], novo: NovoId) {
    let mut i = 0;
    while i < l.len() {
        let mut j = i + 1;
        if let Some(o) = l[i].ss() {
            while j < l.len() && l[j].ss() == Some(o) {
                j += 1;
            }
        }
        let id = (j - i > 1).then(&mut *novo);
        for e in &mut l[i..j] {
            e.por_ss(id.clone());
        }
        i = j;
    }
}

/// O exercício `i` está em superset com o seguinte.
pub fn ligado<T: ComSs>(l: &[T], i: usize) -> bool {
    i + 1 < l.len() && l[i].ss().is_some() && l[i].ss() == l[i + 1].ss()
}

/// Liga `i` (e o superset dele) ao seguinte, ou separa-os se já estão ligados.
pub fn alternar<T: ComSs>(l: &mut [T], i: usize, novo: NovoId) {
    if i + 1 >= l.len() {
        return;
    }
    let (id, velho) = if ligado(l, i) {
        (novo(), l[i].ss().map(str::to_owned))
    } else {
        (l[i].ss().map_or_else(&mut *novo, str::to_owned), l[i + 1].ss().map(str::to_owned))
    };
    if !ligado(l, i) {
        l[i].por_ss(Some(id.clone()));
    }
    let mut k = i + 1;
    while k < l.len() && (k == i + 1 || (velho.is_some() && l[k].ss() == velho.as_deref())) {
        l[k].por_ss(Some(id.clone()));
        k += 1;
    }
    normalizar(l, novo);
}

pub fn tirar<T: ComSs>(l: &mut [T], i: usize, novo: NovoId) {
    if let Some(e) = l.get_mut(i) {
        e.por_ss(None);
        normalizar(l, novo);
    }
}

/// Cada superset e a sua letra ('A', 'B'…), pela ordem em que aparecem.
pub fn letras<T: ComSs>(l: &[T]) -> Vec<(String, u8)> {
    let mut v: Vec<(String, u8)> = Vec::new();
    for s in l.iter().filter_map(ComSs::ss) {
        if !v.iter().any(|(x, _)| x == s) {
            v.push((s.to_owned(), b'A' + (v.len() % 26) as u8));
        }
    }
    v
}
