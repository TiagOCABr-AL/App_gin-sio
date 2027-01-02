//! Regras do treino.

pub mod analise;
pub mod em_curso;
pub mod rotinas;
pub mod supersets;
pub mod textos;

/// Gera identificadores novos (injetado por quem chama).
pub type NovoId<'a> = &'a mut dyn FnMut() -> String;

/// Maior valor, com 0 como mínimo.
pub fn maximo(v: impl Iterator<Item = f64>) -> f64 {
    v.fold(0.0, f64::max)
}
