//! Sincronização da app com o servidor de casa (`docs/PROTOCOLO.md`), sem rede nem relógio próprios: o Kotlin entrega o
//! que chega do servidor e leva o que é para enviar.

pub mod armazem;
pub mod documentos;
pub mod motor;
mod protocolo;
mod vista;

pub use motor::{Efeitos, Motor, gravar};
pub use vista::{Mudanca, Passo};
