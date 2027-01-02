//! Formato binário entre o Kotlin e o Rust (o par deste ficheiro é `Codec.kt`). Inteiros em little-endian, textos em
//! UTF-8 com o tamanho antes, opcionais com um byte (0/1) antes. Só circula dentro da app: nunca é gravado.

use std::sync::Arc;

pub struct Leitor<'a> {
    b: &'a [u8],
    p: usize,
}

impl<'a> Leitor<'a> {
    pub fn novo(b: &'a [u8]) -> Self {
        Leitor { b, p: 0 }
    }
    pub fn bytes(&mut self, n: usize) -> &'a [u8] {
        let r = &self.b[self.p..self.p + n];
        self.p += n;
        r
    }
    pub fn u8(&mut self) -> u8 {
        self.bytes(1)[0]
    }
    pub fn u16(&mut self) -> u16 {
        u16::from_le_bytes(self.bytes(2).try_into().expect("2"))
    }
    pub fn texto(&mut self) -> &'a str {
        let n = i32::ler(self) as usize;
        std::str::from_utf8(self.bytes(n)).expect("UTF-8")
    }
    pub fn ler<T: Bin>(&mut self) -> T {
        T::ler(self)
    }
}

pub trait Bin: Sized {
    fn esc(&self, w: &mut Vec<u8>);
    fn ler(r: &mut Leitor) -> Self;
}

macro_rules! numeros {
    ($($t:ty => $n:literal),*) => { $(impl Bin for $t {
        fn esc(&self, w: &mut Vec<u8>) { w.extend_from_slice(&self.to_le_bytes()); }
        fn ler(r: &mut Leitor) -> Self { <$t>::from_le_bytes(r.bytes($n).try_into().expect("tamanho")) }
    })* };
}
numeros!(i32 => 4, u32 => 4, i64 => 8, u64 => 8, f32 => 4, f64 => 8);

impl Bin for bool {
    fn esc(&self, w: &mut Vec<u8>) {
        w.push(u8::from(*self));
    }
    fn ler(r: &mut Leitor) -> Self {
        r.u8() != 0
    }
}

impl Bin for usize {
    fn esc(&self, w: &mut Vec<u8>) {
        (*self as i32).esc(w);
    }
    fn ler(r: &mut Leitor) -> Self {
        i32::ler(r) as usize
    }
}

impl Bin for String {
    fn esc(&self, w: &mut Vec<u8>) {
        self.as_str().esc_texto(w);
    }
    fn ler(r: &mut Leitor) -> Self {
        r.texto().to_owned()
    }
}

pub trait EscTexto {
    fn esc_texto(&self, w: &mut Vec<u8>);
}
impl EscTexto for str {
    fn esc_texto(&self, w: &mut Vec<u8>) {
        (self.len() as i32).esc(w);
        w.extend_from_slice(self.as_bytes());
    }
}

impl<T: Bin> Bin for Option<T> {
    fn esc(&self, w: &mut Vec<u8>) {
        w.push(u8::from(self.is_some()));
        if let Some(v) = self {
            v.esc(w);
        }
    }
    fn ler(r: &mut Leitor) -> Self {
        (r.u8() != 0).then(|| T::ler(r))
    }
}

impl<T: Bin> Bin for Vec<T> {
    fn esc(&self, w: &mut Vec<u8>) {
        self.len().esc(w);
        for v in self {
            v.esc(w);
        }
    }
    fn ler(r: &mut Leitor) -> Self {
        let n = usize::ler(r);
        let mut v = Vec::with_capacity(n.min(65_536));
        for _ in 0..n {
            v.push(T::ler(r));
        }
        v
    }
}

impl<T: Bin> Bin for Arc<T> {
    fn esc(&self, w: &mut Vec<u8>) {
        (**self).esc(w);
    }
    fn ler(r: &mut Leitor) -> Self {
        Arc::new(T::ler(r))
    }
}

macro_rules! tuplos {
    ($($($n:ident $i:tt),+;)*) => { $(impl<$($n: Bin),+> Bin for ($($n,)+) {
        fn esc(&self, w: &mut Vec<u8>) { $(self.$i.esc(w);)+ }
        fn ler(r: &mut Leitor) -> Self { ($($n::ler(r),)+) }
    })* };
}
tuplos! {
    A 0, B 1;
    A 0, B 1, C 2;
    A 0, B 1, C 2, D 3;
    A 0, B 1, C 2, D 3, E 4;
    A 0, B 1, C 2, D 3, E 4, F 5;
    A 0, B 1, C 2, D 3, E 4, F 5, G 6;
    A 0, B 1, C 2, D 3, E 4, F 5, G 6, H 7;
}
