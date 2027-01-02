//! Textos e valores de uma série.

use crate::modelo::{Exercicio, Serie, TipoEx, TipoSerie};
use crate::num::{arredondar, fmt_kg, fmt_n, js, nz};

/// 1RM estimado (Epley): 0 sem kg ou reps; 1 repetição → kg.
pub fn e1rm(s: &Serie) -> f64 {
    match (nz(s.kg), nz(s.reps)) {
        (Some(kg), Some(1.0)) => kg,
        (Some(kg), Some(r)) => kg * (1.0 + r / 30.0),
        _ => 0.0,
    }
}

/// Valor que decide o recorde de uma série. No peso corporal a carga extra domina.
pub fn principal(tipo: TipoEx, s: &Serie) -> f64 {
    let v = |x: Option<f64>| x.unwrap_or(0.0);
    match tipo {
        TipoEx::Kg => e1rm(s),
        TipoEx::Pc => v(s.kg) * 1000.0 + v(s.reps),
        TipoEx::Reps => v(s.reps),
        TipoEx::Tempo => v(s.seg),
        TipoEx::Dist => v(s.km),
    }
}

/// kg × reps (vazios contam 0).
pub fn vol_kg(s: &Serie) -> f64 {
    s.kg.unwrap_or(0.0) * s.reps.unwrap_or(0.0)
}

/// Volume de uma série nos resumos: `(carga + parte do peso corporal) × reps`; só kg, pc e reps.
pub fn vol_total(x: &Exercicio, s: &Serie, peso: Option<f64>) -> f64 {
    let extra = match x.tipo {
        TipoEx::Kg | TipoEx::Pc => s.kg.unwrap_or(0.0),
        TipoEx::Reps => 0.0,
        _ => return 0.0,
    };
    let corpo = if x.pct_corp != 0.0 { nz(peso).map_or(0.0, |p| x.pct_corp * p) } else { 0.0 };
    (extra + corpo) * s.reps.unwrap_or(0.0)
}

/// Arredonda a 0,5 kg.
pub fn meio_kg(x: f64) -> f64 {
    arredondar(x * 2.0) / 2.0
}

/// `"20 kg × 8"`, `"8 reps +5 kg"`, `"40 s"`, `"5 km · 25 min"`; sem valores → `""`.
pub fn de(tipo: TipoEx, s: Option<&Serie>) -> String {
    let Some(s) = s else { return String::new() };
    let v = |x: Option<f64>| x.unwrap_or(0.0);
    match tipo {
        TipoEx::Kg if s.kg.is_some() || s.reps.is_some() => format!("{} kg × {}", fmt_kg(v(s.kg)), js(v(s.reps))),
        TipoEx::Reps => s.reps.map_or(String::new(), |r| format!("{} reps", js(r))),
        TipoEx::Pc => s.reps.map_or(String::new(), |r| {
            let carga = nz(s.kg).map_or(String::new(), |kg| format!(" +{} kg", fmt_kg(kg)));
            format!("{} reps{carga}", js(r))
        }),
        TipoEx::Tempo => s.seg.map_or(String::new(), |x| format!("{} s", js(x))),
        TipoEx::Dist if s.km.is_some() || s.min.is_some() => format!("{} km · {} min", fmt_n(v(s.km), 2), fmt_n(v(s.min), 2)),
        _ => String::new(),
    }
}

/// Coluna "Anterior": [`de`] ou `"—"`.
pub fn anterior(tipo: TipoEx, s: Option<&Serie>) -> String {
    let t = de(tipo, s);
    if t.is_empty() { "—".into() } else { t }
}

/// Rótulos dos círculos: as normais numeradas, as outras pela letra.
pub fn rotulos(series: &[Serie]) -> Vec<String> {
    let mut n = 0;
    series
        .iter()
        .map(|s| {
            if s.tipo == TipoSerie::N {
                n += 1;
                n.to_string()
            } else {
                s.tipo.cod().into()
            }
        })
        .collect()
}

/// Linha por baixo da série: `"RPE 8,5 · nota"`.
pub fn extra(s: &Serie) -> String {
    let nota = s.nota.as_deref().unwrap_or("");
    match nz(s.rpe) {
        Some(r) if nota.is_empty() => format!("RPE {}", fmt_n(r, 2)),
        Some(r) => format!("RPE {} · {nota}", fmt_n(r, 2)),
        None => nota.into(),
    }
}

/// Terceira coluna do detalhe do treino: RPE e 1RM estimado.
pub fn detalhe(tipo: TipoEx, s: &Serie) -> String {
    let rpe = nz(s.rpe).map_or(String::new(), |r| format!("RPE {} · ", fmt_n(r, 2)));
    let rm = e1rm(s);
    if tipo == TipoEx::Kg && rm != 0.0 { format!("{rpe}1RM ≈ {} kg", fmt_kg(rm)) } else { rpe }
}

pub fn nome_serie(t: TipoSerie) -> &'static str {
    match t {
        TipoSerie::N => "Normal",
        TipoSerie::A => "Aquecimento",
        TipoSerie::F => "Até à falha",
        TipoSerie::D => "Drop set",
    }
}
