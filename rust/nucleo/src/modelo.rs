//! Modelos de dados, com a mesma forma JSON da app web e do servidor.
//!
//! A leitura é tolerante: campos desconhecidos são ignorados, os que faltam (ou vêm a `null`) ficam com o valor por
//! defeito e um campo de topo com o tipo errado não estraga o documento (ver [`ler_doc`]).

use serde_json::{Map, Value};

use crate::codec::{Bin, Leitor};

pub type Obj = Map<String, Value>;

// ---------- JSON ----------

pub trait DeJson: Sized {
    /// None: tipo errado.
    fn de_json(v: &Value) -> Option<Self>;
}

impl DeJson for String {
    fn de_json(v: &Value) -> Option<Self> {
        match v {
            Value::String(s) => Some(s.clone()),
            Value::Number(n) => Some(n.to_string()),
            Value::Bool(b) => Some(b.to_string()),
            _ => None,
        }
    }
}
impl DeJson for f64 {
    fn de_json(v: &Value) -> Option<Self> {
        match v {
            Value::Number(n) => n.as_f64(),
            Value::String(s) => s.trim().parse().ok(),
            _ => None,
        }
        .filter(|x| x.is_finite())
    }
}
impl DeJson for i64 {
    fn de_json(v: &Value) -> Option<Self> {
        match v {
            Value::Number(n) => n.as_i64(),
            Value::String(s) => s.trim().parse().ok(),
            _ => None,
        }
        .or_else(|| f64::de_json(v).map(|x| x as i64))
    }
}
impl DeJson for i32 {
    fn de_json(v: &Value) -> Option<Self> {
        i64::de_json(v).and_then(|n| n.try_into().ok())
    }
}
impl DeJson for bool {
    fn de_json(v: &Value) -> Option<Self> {
        match v {
            Value::Bool(b) => Some(*b),
            Value::String(s) if s == "true" => Some(true),
            Value::String(s) if s == "false" => Some(false),
            _ => None,
        }
    }
}
impl<T: DeJson> DeJson for Option<T> {
    fn de_json(v: &Value) -> Option<Self> {
        if v.is_null() { Some(None) } else { T::de_json(v).map(Some) }
    }
}
impl<T: DeJson> DeJson for Vec<T> {
    fn de_json(v: &Value) -> Option<Self> {
        v.as_array()?.iter().map(T::de_json).collect()
    }
}

fn campo<T: DeJson>(o: &Obj, k: &str, padrao: T) -> Option<T> {
    match o.get(k) {
        None | Some(Value::Null) => Some(padrao),
        Some(v) => T::de_json(v),
    }
}

pub trait ParaJson {
    /// Ausente no documento (a web omite os `null`).
    fn omitir(&self) -> bool {
        false
    }
    fn json(&self, s: &mut String);
}
impl ParaJson for String {
    fn json(&self, s: &mut String) {
        texto_json(self, s);
    }
}
/// Números inteiros sem ".0" (25, não 25.0), como na web.
impl ParaJson for f64 {
    fn json(&self, s: &mut String) {
        use std::fmt::Write;
        let _ = if self.fract() == 0.0 && self.abs() < 9e15 { write!(s, "{}", *self as i64) } else { write!(s, "{}", Value::from(*self)) };
    }
}
impl ParaJson for i64 {
    fn json(&self, s: &mut String) {
        s.push_str(&self.to_string());
    }
}
impl ParaJson for i32 {
    fn json(&self, s: &mut String) {
        s.push_str(&self.to_string());
    }
}
impl ParaJson for bool {
    fn json(&self, s: &mut String) {
        s.push_str(if *self { "true" } else { "false" });
    }
}
impl<T: ParaJson> ParaJson for Option<T> {
    fn omitir(&self) -> bool {
        self.is_none()
    }
    fn json(&self, s: &mut String) {
        match self {
            Some(v) => v.json(s),
            None => s.push_str("null"),
        }
    }
}
impl<T: ParaJson> ParaJson for Vec<T> {
    fn json(&self, s: &mut String) {
        s.push('[');
        for (i, v) in self.iter().enumerate() {
            if i > 0 {
                s.push(',');
            }
            v.json(s);
        }
        s.push(']');
    }
}

pub fn texto_json(t: &str, s: &mut String) {
    if t.bytes().all(|c| c >= 0x20 && c != b'"' && c != b'\\') {
        s.push('"');
        s.push_str(t);
        s.push('"');
    } else {
        s.push_str(&serde_json::to_string(t).expect("texto"));
    }
}

pub fn para_json(v: &impl ParaJson) -> String {
    let mut s = String::with_capacity(256);
    v.json(&mut s);
    s
}

/// Lê um documento sem nunca o perder por causa de um campo: se algum campo de topo tiver o tipo errado, esse campo
/// fica com o valor por defeito. None só se faltar o essencial (ex.: o id).
pub fn ler_doc<T: DeJson>(o: &Obj) -> Option<T> {
    let v = Value::Object(o.clone());
    if let Some(x) = T::de_json(&v) {
        return Some(x);
    }
    let mut bons = Obj::new();
    if let Some(id) = o.get("id") {
        bons.insert("id".into(), id.clone());
    }
    for (k, c) in o {
        if k == "id" {
            continue;
        }
        let mut so = Obj::new();
        if let Some(id) = o.get("id") {
            so.insert("id".into(), id.clone());
        }
        so.insert(k.clone(), c.clone());
        if T::de_json(&Value::Object(so)).is_some() {
            bons.insert(k.clone(), c.clone());
        }
    }
    T::de_json(&Value::Object(bons))
}

// ---------- definição dos modelos ----------

macro_rules! bin {
    ($n:ident { $($c:ident),* $(,)? }) => {
        impl Bin for $n {
            fn esc(&self, w: &mut Vec<u8>) { $(self.$c.esc(w);)* }
            fn ler(r: &mut Leitor) -> Self { $(let $c = Bin::ler(r);)* $n { $($c),* } }
        }
    };
}
pub(crate) use bin;

/// Estrutura com JSON tolerante. `obrigatorio` = campos sem os quais o documento não serve.
macro_rules! modelo {
    ($(#[$m:meta])* $n:ident $([$($ob:literal),*])? { $($(#[$mc:meta])* $c:ident $k:literal : $t:ty = $p:expr;)* }) => {
        $(#[$m])*
        #[derive(Clone, Debug, PartialEq)]
        pub struct $n { $($(#[$mc])* pub $c: $t),* }
        impl Default for $n {
            fn default() -> Self { $n { $($c: $p),* } }
        }
        impl DeJson for $n {
            fn de_json(v: &Value) -> Option<Self> {
                let o = v.as_object()?;
                $($(if matches!(o.get($ob), None | Some(Value::Null)) { return None; })*)?
                Some($n { $($c: campo(o, $k, $p)?),* })
            }
        }
        impl ParaJson for $n {
            fn json(&self, s: &mut String) {
                s.push('{');
                let mut n = 0;
                $(if !self.$c.omitir() {
                    if n > 0 { s.push(','); }
                    n += 1;
                    s.push_str(concat!("\"", $k, "\":"));
                    self.$c.json(s);
                })*
                let _ = n;
                s.push('}');
            }
        }
    };
}

macro_rules! enumerado {
    ($(#[$m:meta])* $n:ident { $($v:ident $k:literal),* }) => {
        $(#[$m])*
        #[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
        #[repr(u8)]
        pub enum $n { $($v),* }
        impl $n {
            pub const TODOS: &'static [$n] = &[$($n::$v),*];
            pub fn cod(self) -> &'static str { match self { $($n::$v => $k),* } }
        }
        impl DeJson for $n {
            // valor desconhecido → o primeiro (valor por defeito)
            fn de_json(v: &Value) -> Option<Self> {
                let t = v.as_str()?;
                Some(Self::TODOS.iter().copied().find(|x| x.cod() == t).unwrap_or(Self::TODOS[0]))
            }
        }
        impl ParaJson for $n {
            fn json(&self, s: &mut String) { s.push('"'); s.push_str(self.cod()); s.push('"'); }
        }
        impl Bin for $n {
            fn esc(&self, w: &mut Vec<u8>) { w.push(*self as u8); }
            fn ler(r: &mut Leitor) -> Self { Self::TODOS[r.u8() as usize] }
        }
    };
}
pub(crate) use enumerado;

enumerado! {
    /// Que campos uma série regista: peso e repetições, peso corporal + carga, só repetições, tempo, distância.
    TipoEx { Kg "kg", Pc "pc", Reps "reps", Tempo "tempo", Dist "dist" }
}
enumerado! {
    /// Normal, aquecimento, até à falha, drop set.
    TipoSerie { N "N", A "A", F "F", D "D" }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Campo { Kg, Reps, Seg, Km, Min }

impl Campo {
    pub const TODOS: [Campo; 5] = [Campo::Kg, Campo::Reps, Campo::Seg, Campo::Km, Campo::Min];
    pub fn cabecalho(self) -> &'static str {
        match self {
            Campo::Kg => "kg",
            Campo::Reps => "Reps",
            Campo::Seg => "Seg",
            Campo::Km => "km",
            Campo::Min => "Min",
        }
    }
}
impl Bin for Campo {
    fn esc(&self, w: &mut Vec<u8>) {
        w.push(*self as u8);
    }
    fn ler(r: &mut Leitor) -> Self {
        Self::TODOS[r.u8() as usize]
    }
}

impl TipoEx {
    pub fn colunas(self) -> &'static [Campo] {
        match self {
            TipoEx::Kg | TipoEx::Pc => &[Campo::Kg, Campo::Reps],
            TipoEx::Reps => &[Campo::Reps],
            TipoEx::Tempo => &[Campo::Seg],
            TipoEx::Dist => &[Campo::Km, Campo::Min],
        }
    }
    /// O campo pode ficar vazio ao marcar a série.
    pub fn opcional(self, c: Campo) -> bool {
        self == TipoEx::Pc && c == Campo::Kg
    }
    pub fn cabecalho(self, c: Campo) -> &'static str {
        if self.opcional(c) { "+kg" } else { c.cabecalho() }
    }
    pub fn nome(self) -> &'static str {
        match self {
            TipoEx::Kg => "Peso e repetições",
            TipoEx::Pc => "Peso corporal + carga extra (opcional)",
            TipoEx::Reps => "Só repetições",
            TipoEx::Tempo => "Tempo",
            TipoEx::Dist => "Distância e tempo",
        }
    }
}

modelo! {
    Exercicio ["id"] {
        id "id": String = String::new();
        nome "nome": String = String::new();
        grupo "grupo": String = "Outro".into();
        equip "equip": String = "Outro".into();
        tipo "tipo": TipoEx = TipoEx::Kg;
        pct_corp "pctCorp": f64 = 0.0;
        /// Escondido das listas, mas os treinos antigos continuam a mostrá-lo.
        apagado "apagado": bool = false;
    }
}
bin!(Exercicio { id, nome, grupo, equip, tipo, pct_corp, apagado });

modelo! {
    Serie {
        tipo "tipo": TipoSerie = TipoSerie::N;
        /// None em documentos antigos: conta como feita.
        feito "feito": Option<bool> = None;
        kg "kg": Option<f64> = None;
        reps "reps": Option<f64> = None;
        seg "seg": Option<f64> = None;
        km "km": Option<f64> = None;
        min "min": Option<f64> = None;
        rpe "rpe": Option<f64> = None;
        nota "nota": Option<String> = None;
    }
}
/// É o que mais circula entre o Kotlin e o Rust: um mapa de 16 bits diz o que existe, e só isso é escrito.
impl Bin for Serie {
    fn esc(&self, w: &mut Vec<u8>) {
        let nums = [self.kg, self.reps, self.seg, self.km, self.min, self.rpe];
        let mut m = self.tipo as u16 | (match self.feito { None => 0, Some(false) => 1, Some(true) => 2 } << 2);
        for (i, v) in nums.iter().enumerate() {
            m |= u16::from(v.is_some()) << (4 + i);
        }
        m |= u16::from(self.nota.is_some()) << 10;
        w.extend_from_slice(&m.to_le_bytes());
        for v in nums.into_iter().flatten() {
            v.esc(w);
        }
        if let Some(n) = &self.nota {
            n.esc(w);
        }
    }
    fn ler(r: &mut Leitor) -> Self {
        let m = r.u16();
        let mut n = |i: u16| (m >> (4 + i) & 1 == 1).then(|| f64::ler(r));
        let (kg, reps, seg, km, min, rpe) = (n(0), n(1), n(2), n(3), n(4), n(5));
        Serie {
            tipo: TipoSerie::TODOS[usize::from(m & 3)],
            feito: match m >> 2 & 3 { 0 => None, 1 => Some(false), _ => Some(true) },
            kg, reps, seg, km, min, rpe,
            nota: (m >> 10 & 1 == 1).then(|| String::ler(r)),
        }
    }
}

impl Serie {
    pub fn feita(&self) -> bool {
        self.feito != Some(false)
    }
    pub fn marcada(&self) -> bool {
        self.feito == Some(true)
    }
    pub fn aquec(&self) -> bool {
        self.tipo == TipoSerie::A
    }
    pub fn valor(&self, c: Campo) -> Option<f64> {
        match c {
            Campo::Kg => self.kg,
            Campo::Reps => self.reps,
            Campo::Seg => self.seg,
            Campo::Km => self.km,
            Campo::Min => self.min,
        }
    }
    pub fn por(&mut self, c: Campo, v: Option<f64>) {
        *match c {
            Campo::Kg => &mut self.kg,
            Campo::Reps => &mut self.reps,
            Campo::Seg => &mut self.seg,
            Campo::Km => &mut self.km,
            Campo::Min => &mut self.min,
        } = v;
    }
    /// Não feita e com algum valor escrito.
    pub fn preenchida(&self) -> bool {
        !self.marcada() && Campo::TODOS.iter().any(|c| self.valor(*c).is_some())
    }
    pub fn por_fazer(tipo: TipoSerie) -> Serie {
        Serie { tipo, feito: Some(false), ..Default::default() }
    }
}

modelo! {
    /// Objetivo vindo da rotina; `reps` é texto livre ("8-12").
    Alvo {
        reps "reps": String = String::new();
        kg "kg": Option<f64> = None;
    }
}
bin!(Alvo { reps, kg });

modelo! {
    ExTreino ["exId"] {
        ex_id "exId": String = String::new();
        nota "nota": String = String::new();
        /// Exercícios seguidos com o mesmo `ss` formam um superset.
        ss "ss": Option<String> = None;
        descanso "descanso": Option<i32> = None;
        alvo "alvo": Option<Alvo> = None;
        sug_kg "sugKg": Option<f64> = None;
        sem_sug "semSug": Option<bool> = None;
        sem_aq "semAq": Option<bool> = None;
        series "series": Vec<Serie> = Vec::new();
    }
}
bin!(ExTreino { ex_id, nota, ss, descanso, alvo, sug_kg, sem_sug, sem_aq, series });

modelo! {
    /// Treino terminado, ou em curso (sem `fim`, `notas` e `prs`).
    Treino ["id"] {
        id "id": String = String::new();
        nome "nome": String = String::new();
        rotina_id "rotinaId": Option<String> = None;
        inicio "inicio": i64 = 0;
        fim "fim": Option<i64> = None;
        notas "notas": String = String::new();
        prs "prs": Option<i32> = None;
        importado "importado": Option<String> = None;
        exercicios "exercicios": Vec<ExTreino> = Vec::new();
    }
}
bin!(Treino { id, nome, rotina_id, inicio, fim, notas, prs, importado, exercicios });

impl Treino {
    pub fn duracao_ms(&self) -> i64 {
        self.fim.unwrap_or(self.inicio) - self.inicio
    }
}

modelo! {
    ExRotina ["exId"] {
        ex_id "exId": String = String::new();
        series "series": i32 = 3;
        reps "reps": String = String::new();
        kg "kg": Option<f64> = None;
        descanso "descanso": i32 = 90;
        ss "ss": Option<String> = None;
    }
}
bin!(ExRotina { ex_id, series, reps, kg, descanso, ss });

modelo! {
    Rotina ["id"] {
        id "id": String = String::new();
        nome "nome": String = String::new();
        notas "notas": String = String::new();
        ordem "ordem": i32 = 0;
        exercicios "exercicios": Vec<ExRotina> = Vec::new();
    }
}
bin!(Rotina { id, nome, notas, ordem, exercicios });

modelo! {
    Medida ["id"] {
        id "id": String = String::new();
        data "data": i64 = 0;
        notas "notas": String = String::new();
        peso "peso": Option<f64> = None;
        gordura "gordura": Option<f64> = None;
        cintura "cintura": Option<f64> = None;
        peito "peito": Option<f64> = None;
        anca "anca": Option<f64> = None;
        braco "braco": Option<f64> = None;
        coxa "coxa": Option<f64> = None;
        gemeo "gemeo": Option<f64> = None;
    }
}
bin!(Medida { id, data, notas, peso, gordura, cintura, peito, anca, braco, coxa, gemeo });

modelo! {
    /// Documento `definicoes/geral`.
    Definicoes {
        cor "cor": String = String::new();
        tema "tema": String = "auto".into();
        descanso "descanso": i32 = 90;
        inc_kg "incKg": f64 = 2.5;
        sugestoes "sugestoes": bool = true;
        som "som": bool = true;
        vibrar "vibrar": bool = true;
        ecra "ecra": bool = true;
        notif "notif": bool = true;
    }
}
bin!(Definicoes { cor, tema, descanso, inc_kg, sugestoes, som, vibrar, ecra, notif });

/// Notas fixas por exercício (documento `definicoes/notas-ex`).
pub type Notas = indexmap::IndexMap<String, String>;

impl Bin for Notas {
    fn esc(&self, w: &mut Vec<u8>) {
        self.len().esc(w);
        for (k, v) in self {
            k.esc(w);
            v.esc(w);
        }
    }
    fn ler(r: &mut Leitor) -> Self {
        (0..usize::ler(r)).map(|_| (String::ler(r), String::ler(r))).collect()
    }
}

/// Conjunto de documentos para importar.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Pacote {
    pub rotinas: Vec<Rotina>,
    pub treinos: Vec<Treino>,
    pub exercicios: Vec<Exercicio>,
    pub medidas: Vec<Medida>,
    pub def: Option<Definicoes>,
    pub notas_ex: Notas,
}
bin!(Pacote { rotinas, treinos, exercicios, medidas, def, notas_ex });

#[cfg(test)]
mod testes {
    use super::*;

    fn obj(t: &str) -> Obj {
        serde_json::from_str(t).unwrap()
    }

    #[test]
    fn json_tolerante() {
        let t: Treino = ler_doc(&obj(r#"{"id":"a","nome":null,"inicio":5,"futuro":{"x":1},"exercicios":"isto não é lista","prs":"2"}"#)).unwrap();
        assert_eq!((t.id.as_str(), t.nome.as_str(), t.inicio, t.exercicios.len(), t.prs), ("a", "", 5, 0, Some(2)));
        let d: Definicoes = ler_doc(&obj(r#"{"descanso":"abc","tema":"escuro","incKg":5}"#)).unwrap();
        assert_eq!((d.descanso, d.tema.as_str(), d.inc_kg), (90, "escuro", 5.0));
        assert!(ler_doc::<Rotina>(&obj(r#"{"nome":"sem id"}"#)).is_none());
        let s: Serie = ler_doc(&obj(r#"{"tipo":"Z","kg":22.5,"reps":8}"#)).unwrap();
        assert_eq!(para_json(&s), r#"{"tipo":"N","kg":22.5,"reps":8}"#);
    }

    #[test]
    fn ida_e_volta() {
        let t: Treino = ler_doc(&obj(r#"{"id":"a","nome":"Peito \"A\"\n","inicio":1,"fim":2,"rotinaId":"r","exercicios":[{"exId":"b-x","ss":"s1","alvo":{"reps":"8-12","kg":20},"semAq":true,
            "series":[{"tipo":"A","feito":true,"kg":10.25,"reps":8},{"tipo":"D","feito":false,"seg":30,"km":1.5,"min":2,"rpe":8.5,"nota":"é"}]}]}"#)).unwrap();
        let mut w = Vec::new();
        t.esc(&mut w);
        assert_eq!(Treino::ler(&mut Leitor::novo(&w)), t);
        assert_eq!(ler_doc::<Treino>(&obj(&para_json(&t))).unwrap(), t);
    }
}
