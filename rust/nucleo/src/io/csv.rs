//! Exportação para folha de cálculo, igual à da app web: UTF-8 com BOM, CRLF, números como no JavaScript.

use std::borrow::Cow;
use std::collections::HashMap;

use jiff::tz::TimeZone;

use crate::biblioteca::Catalogo;
use crate::datas::{iso_dia, iso_minutos};
use crate::estatisticas::CAMPOS_MED;
use crate::modelo::{Medida, TipoSerie, Treino};
use crate::num::{arredondar, js};

pub const BOM: char = '\u{feff}';

/// As mesmas colunas do Hevy, mais o grupo muscular.
pub const COLUNAS_TREINOS: [&str; 16] = [
    "title", "start_time", "end_time", "description", "exercise_title", "superset_id", "exercise_notes", "set_index", "set_type",
    "weight_kg", "reps", "distance_km", "duration_seconds", "rpe", "set_notes", "muscle_group",
];

fn tipo_hevy(t: TipoSerie) -> &'static str {
    match t {
        TipoSerie::N => "normal",
        TipoSerie::A => "warmup",
        TipoSerie::F => "failure",
        TipoSerie::D => "dropset",
    }
}

/// Texto de uma célula, com aspas quando é preciso.
pub fn celula(t: &str) -> Cow<'_, str> {
    if t.contains(['"', ',', '\n', '\r']) { format!("\"{}\"", t.replace('"', "\"\"")).into() } else { t.into() }
}

struct Linha<'a> {
    s: &'a mut String,
    primeira: bool,
}
impl Linha<'_> {
    fn t(&mut self, t: &str) {
        if !std::mem::take(&mut self.primeira) {
            self.s.push(',');
        }
        self.s.push_str(&celula(t));
    }
    fn n(&mut self, v: Option<f64>) {
        self.t(&v.map_or(String::new(), js));
    }
    fn fim(self) {
        self.s.push_str("\r\n");
    }
}

/// Uma linha por série, do treino mais antigo para o mais recente (`treinos`: mais recente primeiro).
pub fn treinos(treinos: &[std::sync::Arc<Treino>], cat: &Catalogo, z: &TimeZone) -> String {
    let mut s = String::from(BOM);
    let mut l = Linha { s: &mut s, primeira: true };
    COLUNAS_TREINOS.iter().for_each(|c| l.t(c));
    l.fim();
    for t in treinos.iter().rev() {
        let iso = |ms| iso_minutos(ms, z) + ":00";
        let (ini, fim) = (iso(t.inicio), iso(t.fim.filter(|f| *f != 0).unwrap_or(t.inicio)));
        let mut ss_num: HashMap<&str, usize> = HashMap::new();
        for e in &t.exercicios {
            let x = cat.ex(&e.ex_id);
            let n = ss_num.len();
            let ss = e.ss.as_deref().filter(|s| !s.is_empty()).map(|s| *ss_num.entry(s).or_insert(n));
            for (j, r) in e.series.iter().enumerate() {
                let mut l = Linha { s: &mut s, primeira: true };
                l.t(&t.nome);
                l.t(&ini);
                l.t(&fim);
                l.t(&t.notas);
                l.t(&x.nome);
                l.t(&ss.map_or(String::new(), |n| n.to_string()));
                l.t(&e.nota);
                l.t(&j.to_string());
                l.t(tipo_hevy(r.tipo));
                l.n(r.kg);
                l.n(r.reps);
                l.n(r.km);
                l.n(r.seg.or(r.min.map(|m| arredondar(m * 60.0))));
                l.n(r.rpe);
                l.t(r.nota.as_deref().unwrap_or(""));
                l.t(&x.grupo);
                l.fim();
            }
        }
    }
    s
}

pub fn medidas(medidas: &[Medida], z: &TimeZone) -> String {
    let mut s = String::from(BOM);
    let mut l = Linha { s: &mut s, primeira: true };
    l.t("data");
    for (r, u) in CAMPOS_MED {
        l.t(&format!("{r} ({u})"));
    }
    l.t("notas");
    l.fim();
    for m in medidas {
        let mut l = Linha { s: &mut s, primeira: true };
        l.t(&iso_dia(m.data, z));
        m.valores().into_iter().for_each(|v| l.n(v));
        l.t(&m.notas);
        l.fim();
    }
    s
}
