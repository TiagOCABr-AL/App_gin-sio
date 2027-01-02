//! Ecrãs Progresso, exercício e Medidas: números, semanas, calendário e gráficos.

use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use indexmap::IndexMap;
use jiff::ToSpan;
use jiff::civil::Date;
use jiff::tz::TimeZone;

use crate::codec::{Bin, Leitor};
use crate::datas::{DIA_MS, MESES, dia, dia_semana, epoch, f_data, f_data_ano, fmt_dur, inicio_dia, mais_dias, segunda_de};
use crate::modelo::{Exercicio, Medida, Serie, TipoEx, Treino, bin};
use crate::num::{fmt_kg, fmt_n, js, ler, nz};
use crate::regras::analise::Analise;
use crate::regras::{maximo, textos};

const HORA_MS: f64 = 3_600_000.0;

#[derive(Default, Clone)]
pub struct EstatSemana {
    pub treinos: i32,
    pub dias: i32,
    pub volume: f64,
    pub series: i32,
    pub duracao_ms: i64,
    pub grupos: Vec<(String, i32)>,
}
bin!(EstatSemana { treinos, dias, volume, series, duracao_ms, grupos });

/// (valor, rótulo, comparação com a semana passada, destacar)
pub type Mosaico4 = (String, String, String, bool);

pub struct LinhaExercicio {
    pub ex_id: String,
    pub nome: String,
    pub sigla: String,
    pub treinos: i32,
    pub melhor: String,
    pub sub: String,
}

/// Tudo o que o ecrã Progresso mostra, calculado numa só passagem pelos treinos.
pub struct Progresso {
    hoje: Date,
    /// Dia (desde 1970) → posições dos treinos.
    por_dia: HashMap<i64, Vec<u32>>,
    pub total: i32,
    pub este_mes: i32,
    pub semanas_seguidas: i32,
    pub horas: f64,
    /// (valor, rótulo)
    pub numeros: Vec<(String, String)>,
    pub inicio_semana: i64,
    pub desde: String,
    pub atual: EstatSemana,
    pub anterior: EstatSemana,
    pub mosaicos: Vec<Mosaico4>,
    pub musculos: Vec<(String, i32)>,
    /// (início, rótulo, treinos, volume, horas), da mais antiga para a atual.
    pub semanas: Vec<(i64, String, i32, f64, f64)>,
    /// (grupo, séries, fração do maior)
    pub musculos30: Vec<(String, i32, f32)>,
    pub top: Vec<LinhaExercicio>,
}

#[derive(Default)]
struct AcumSemana {
    e: EstatSemana,
    dias: HashSet<i64>,
    grupos: IndexMap<String, i32>,
}

impl AcumSemana {
    fn juntar(&mut self, a: &Analise, t: &Treino, dia: i64, vol: f64) {
        self.e.treinos += 1;
        self.dias.insert(dia);
        self.e.volume += vol;
        self.e.duracao_ms += t.duracao_ms();
        for e in &t.exercicios {
            let k = e.series.iter().filter(|s| !s.aquec() && s.feita()).count() as i32;
            self.e.series += k;
            *self.grupos.entry(grupo(&a.ex(&e.ex_id))).or_default() += k;
        }
    }
    fn fechar(self) -> EstatSemana {
        EstatSemana { dias: self.dias.len() as i32, grupos: self.grupos.into_iter().collect(), ..self.e }
    }
}

struct AcumEx {
    tipo: TipoEx,
    blocos: i32,
    melhor_v: f64,
    melhor: Option<Serie>,
}

fn grupo(x: &Exercicio) -> String {
    if x.grupo.is_empty() { "Outro".into() } else { x.grupo.clone() }
}

fn plural(n: i32, um: &str, varios: &str) -> String {
    format!("{n} {}", if n == 1 { um } else { varios })
}

/// `"1,2 t"` a partir de 1000 kg, senão `"850 kg"`.
pub fn kg_t(v: f64) -> String {
    if v >= 1000.0 { format!("{} t", fmt_n(v / 1000.0, 1)) } else { format!("{} kg", fmt_kg(v)) }
}

impl Progresso {
    pub fn novo(a: &Analise, agora: i64, z: &TimeZone) -> Self {
        let hoje = dia(agora, z);
        let segunda = segunda_de(hoje);
        let semana = |n: i64| mais_dias(segunda, -7 * n);
        let ini_mes = inicio_dia(hoje.first_of_month(), z);
        let ini_sem = inicio_dia(segunda, z);
        let inicios: Vec<i64> = (0..12).map(|i| inicio_dia(semana(11 - i), z)).collect();
        let lim30 = agora - 30 * DIA_MS;

        let (mut atual, mut anterior) = (AcumSemana::default(), AcumSemana::default());
        let mut s12 = vec![(0i32, 0.0f64, 0.0f64); 12];
        let mut com_treino: HashSet<i64> = HashSet::new();
        let mut por_dia: HashMap<i64, Vec<u32>> = HashMap::new();
        let mut grupos30: IndexMap<String, i32> = IndexMap::new();
        let mut por_ex: IndexMap<&str, AcumEx> = IndexMap::new();
        let (mut este_mes, mut ms_total) = (0, 0i64);

        for (ti, t) in a.treinos.iter().enumerate() {
            let d = dia(t.inicio, z);
            let ed = epoch(d);
            ms_total += t.duracao_ms();
            este_mes += i32::from(t.inicio >= ini_mes);
            com_treino.insert(ed - dia_semana(d));
            por_dia.entry(ed).or_default().push(ti as u32);
            // o volume só é preciso nas últimas 12 semanas (que incluem esta e a anterior)
            if t.inicio >= inicios[0] {
                let vol = a.estat(t, false).0;
                if t.inicio >= ini_sem {
                    atual.juntar(a, t, ed, vol);
                } else if t.inicio >= inicios[10] {
                    anterior.juntar(a, t, ed, vol);
                }
                let s = &mut s12[inicios.partition_point(|i| *i <= t.inicio) - 1];
                s.0 += 1;
                s.1 += vol;
                s.2 += t.duracao_ms() as f64 / HORA_MS;
            }
            for e in &t.exercicios {
                let ac = por_ex.entry(&e.ex_id).or_insert_with(|| AcumEx { tipo: a.ex(&e.ex_id).tipo, blocos: 0, melhor_v: 0.0, melhor: None });
                ac.blocos += 1;
                let mut n = 0;
                for s in e.series.iter().filter(|s| !s.aquec()) {
                    n += 1;
                    let v = if ac.tipo == TipoEx::Kg { s.kg.unwrap_or(0.0) } else { textos::principal(ac.tipo, s) };
                    if v > ac.melhor_v {
                        ac.melhor_v = v;
                        ac.melhor = Some(s.clone());
                    }
                }
                if t.inicio >= lim30 {
                    *grupos30.entry(grupo(&a.ex(&e.ex_id))).or_default() += n;
                }
            }
        }

        // semanas seguidas: a atual sem treino ainda não quebra a sequência
        let mut w = epoch(segunda);
        if !com_treino.contains(&w) {
            w -= 7;
        }
        let mut seq = 0;
        while com_treino.contains(&w) {
            seq += 1;
            w -= 7;
        }

        let horas = ms_total as f64 / HORA_MS;
        let (x, y) = (atual.fechar(), anterior.fechar());
        let mos = |valor: String, rotulo: &str, v: f64, antes: f64, texto: String| {
            (valor, rotulo.to_owned(), format!("semana passada: {texto}"), v >= antes && v != 0.0)
        };
        let mosaicos = vec![
            mos(x.dias.to_string(), if x.dias == 1 { "dia de treino" } else { "dias de treino" }, x.dias.into(), y.dias.into(), y.dias.to_string()),
            mos(kg_t(x.volume), "volume", x.volume, y.volume, kg_t(y.volume)),
            mos(x.series.to_string(), "séries", x.series.into(), y.series.into(), y.series.to_string()),
            mos(fmt_dur(x.duracao_ms), "a treinar", x.duracao_ms as f64, y.duracao_ms as f64, fmt_dur(y.duracao_ms)),
        ];
        let mut musculos: Vec<_> = x.grupos.iter().filter(|g| g.1 != 0).cloned().collect();
        musculos.sort_by_key(|g| -g.1);
        let mut g30: Vec<_> = grupos30.into_iter().collect();
        g30.sort_by_key(|g| -g.1);
        let maior = g30.first().map_or(1, |g| g.1).max(1) as f32;
        let mut top: Vec<_> = por_ex.into_iter().collect();
        top.sort_by_key(|(_, ac)| -ac.blocos);
        Progresso {
            hoje,
            por_dia,
            total: a.treinos.len() as i32,
            este_mes,
            semanas_seguidas: seq,
            horas,
            numeros: vec![
                (a.treinos.len().to_string(), "treinos no total".into()),
                (este_mes.to_string(), "este mês".into()),
                (seq.to_string(), if seq == 1 { "semana seguida" } else { "semanas seguidas" }.into()),
                (fmt_n(horas, 1), "horas a treinar".into()),
            ],
            inicio_semana: ini_sem,
            desde: format!("desde {}", f_data(ini_sem, z)),
            atual: x,
            anterior: y,
            mosaicos,
            musculos,
            semanas: (0..12)
                .map(|i| {
                    let d = semana(11 - i as i64);
                    let (n, v, h) = s12[i];
                    (inicios[i], format!("{}/{}", d.day(), d.month()), n, v, h)
                })
                .collect(),
            musculos30: g30.into_iter().map(|(g, n)| (g, n, n as f32 / maior)).collect(),
            top: top
                .into_iter()
                .take(10)
                .map(|(id, ac)| {
                    let x = a.ex(id);
                    let melhor = ac.melhor.map_or("—".into(), |s| textos::de(ac.tipo, Some(&s)));
                    LinhaExercicio {
                        ex_id: id.into(),
                        nome: x.nome.clone(),
                        sigla: if x.grupo.is_empty() { "?".into() } else { x.grupo.chars().take(2).collect() },
                        treinos: ac.blocos,
                        sub: format!("{} · melhor: {melhor}", plural(ac.blocos, "treino", "treinos")),
                        melhor,
                    }
                })
                .collect(),
        }
    }

    /// (valor, altura 0..1, texto, zero) de cada semana. `metrica`: 0 treinos, 1 volume, 2 horas.
    pub fn barras(&self, metrica: u8) -> Vec<(f64, f32, String, bool)> {
        let valores: Vec<f64> = self.semanas.iter().map(|s| match metrica { 0 => s.2.into(), 1 => s.3, _ => s.4 }).collect();
        let maior = maximo(valores.iter().copied()).max(1.0);
        valores.into_iter().map(|v| (v, (100.0 * v / maior * 0.78).max(2.0) as f32 / 100.0, if v == 0.0 { String::new() } else { texto_barra(metrica, v) }, v == 0.0)).collect()
    }

    /// Mês com deslocamento em relação ao atual: (ano, mês, título, total, texto do total, vazios, [(nº de treinos, é hoje)]).
    #[allow(clippy::type_complexity)]
    pub fn calendario(&self, desloc: i32) -> (i32, i32, String, i32, String, i32, Vec<(i32, bool)>) {
        let m = self.hoje.first_of_month().checked_add(i64::from(desloc).months()).unwrap_or(self.hoje.first_of_month());
        let e = epoch(m);
        let dias: Vec<(i32, bool)> = (0..i64::from(m.days_in_month()))
            .map(|d| (self.por_dia.get(&(e + d)).map_or(0, Vec::len) as i32, e + d == epoch(self.hoje)))
            .collect();
        let total = dias.iter().map(|d| d.0).sum();
        let mes = MESES[m.month() as usize - 1];
        let titulo = format!("{}{} {}", mes[..1].to_uppercase(), &mes[1..], m.year());
        (m.year().into(), m.month().into(), titulo, total, plural(total, "treino", "treinos"), dia_semana(m) as i32, dias)
    }

    pub fn treinos_do_dia(&self, dia: i64) -> &[u32] {
        self.por_dia.get(&dia).map_or(&[], Vec::as_slice)
    }
}

pub fn texto_barra(metrica: u8, v: f64) -> String {
    match metrica {
        0 => (v as i64).to_string(),
        1 if v >= 1000.0 => format!("{} t", fmt_n(v / 1000.0, 1)),
        1 => fmt_kg(v),
        _ => fmt_n(v, 1),
    }
}

// ---------- exercício ----------

/// Métricas do gráfico, pela ordem do enum no Kotlin (`MetricaEx`).
#[derive(Clone, Copy, PartialEq)]
#[repr(u8)]
pub enum Metrica { PesoMax, Rm, Volume, RepsMax, RepsTotal, CargaExtra, TempoMax, Distancia, Ritmo }

impl Metrica {
    pub const TODAS: [Metrica; 9] = [
        Metrica::PesoMax, Metrica::Rm, Metrica::Volume, Metrica::RepsMax, Metrica::RepsTotal, Metrica::CargaExtra, Metrica::TempoMax,
        Metrica::Distancia, Metrica::Ritmo,
    ];

    /// Valor de um treino a partir das séries que não são aquecimento (0 = sem ponto).
    pub fn valor<'a>(self, series: impl Iterator<Item = &'a Serie>) -> f64 {
        let v = |x: Option<f64>| x.unwrap_or(0.0);
        match self {
            Metrica::PesoMax | Metrica::CargaExtra => maximo(series.map(|s| v(s.kg))),
            Metrica::Rm => maximo(series.map(textos::e1rm)),
            Metrica::Volume => series.map(textos::vol_kg).fold(0.0, |a, b| a + b),
            Metrica::RepsMax => maximo(series.map(|s| v(s.reps))),
            Metrica::RepsTotal => series.map(|s| v(s.reps)).fold(0.0, |a, b| a + b),
            Metrica::TempoMax => maximo(series.map(|s| v(s.seg))),
            Metrica::Distancia => maximo(series.map(|s| v(s.km))),
            Metrica::Ritmo => {
                let r = series.filter_map(|s| Some(nz(s.min)? / nz(s.km)?)).fold(f64::INFINITY, f64::min);
                if r == f64::INFINITY { 0.0 } else { r }
            }
        }
    }
}

/// (rótulo, texto, data do treino, data por extenso)
pub type MosaicoRecorde = (String, String, Option<i64>, Option<String>);

pub struct ProgressoExercicio {
    pub exercicio: Arc<Exercicio>,
    /// (início do treino, posição do treino, séries do exercício), mais recente primeiro.
    pub sessoes: Vec<(i64, u32, Vec<Serie>)>,
    z: TimeZone,
}

impl ProgressoExercicio {
    pub fn novo(ex_id: &str, a: &Analise, z: TimeZone) -> Self {
        let sessoes = a.sessoes(ex_id).into_iter().map(|(t, s)| (a.treinos[t as usize].inicio, t, s)).collect();
        ProgressoExercicio { exercicio: a.ex(ex_id), sessoes, z }
    }

    pub fn subtitulo(&self) -> String {
        let x = &self.exercicio;
        format!("{} · {} · {}", x.grupo, x.equip, x.tipo.nome())
    }

    fn melhor(&self, rotulo: &str, f: impl Fn(&Serie) -> f64, txt: impl Fn(&Serie) -> String) -> MosaicoRecorde {
        let (mut mv, mut m) = (0.0, None);
        for (q, _, series) in &self.sessoes {
            for s in series.iter().filter(|s| !s.aquec()) {
                let v = f(s);
                if v > mv {
                    (mv, m) = (v, Some((s, *q)));
                }
            }
        }
        match m {
            None => (rotulo.into(), "—".into(), None, None),
            Some((s, q)) => (rotulo.into(), txt(s), Some(q), Some(f_data_ano(q, &self.z))),
        }
    }

    pub fn recordes(&self) -> Vec<MosaicoRecorde> {
        let v = |x: Option<f64>| x.unwrap_or(0.0);
        let tipo = self.exercicio.tipo;
        let texto = |s: &Serie| textos::de(tipo, Some(s));
        match tipo {
            TipoEx::Kg => vec![
                self.melhor("Peso máximo", |s| v(s.kg), |s| format!("{} kg × {}", fmt_kg(v(s.kg)), js(v(s.reps)))),
                self.melhor("1RM estimado", textos::e1rm, |s| format!("{} kg", fmt_kg(textos::e1rm(s)))),
                self.melhor("Melhor série", textos::vol_kg, |s| format!("{} kg", fmt_kg(textos::vol_kg(s)))),
            ],
            TipoEx::Pc => vec![
                self.melhor("Mais repetições", |s| v(s.reps), texto),
                self.melhor("Mais carga extra", |s| textos::principal(TipoEx::Pc, s), |s| {
                    if v(s.kg) != 0.0 { texto(s) } else { "sem carga".into() }
                }),
            ],
            _ => vec![self.melhor("Melhor marca", |s| textos::principal(tipo, s), texto)],
        }
    }

    /// Pontos do gráfico, do treino mais antigo para o mais recente.
    pub fn serie(&self, m: Metrica) -> Vec<(i64, f64)> {
        self.sessoes
            .iter()
            .rev()
            .map(|(q, _, series)| (*q, m.valor(series.iter().filter(|s| !s.aquec()))))
            .filter(|p| p.1 > 0.0)
            .collect()
    }

    /// (posição do treino, data, séries por extenso)
    pub fn historico(&self) -> Vec<(u32, String, String)> {
        self.sessoes
            .iter()
            .map(|(q, t, series)| {
                let l: Vec<String> = series.iter().map(|s| textos::de(self.exercicio.tipo, Some(s))).collect();
                (*t, f_data_ano(*q, &self.z), l.join(" · "))
            })
            .collect()
    }
}

// ---------- gráfico de linhas ----------

fn ou(a: f64, b: f64) -> f64 {
    if a == 0.0 || a.is_nan() { b } else { a }
}

/// Intervalo vertical e passo da grelha: (y0, y1, passo).
pub fn escala(valores: impl Iterator<Item = f64> + Clone) -> (f64, f64, f64) {
    let y0 = valores.clone().fold(f64::INFINITY, f64::min);
    let y1 = valores.fold(f64::NEG_INFINITY, f64::max);
    let margem = ou(ou((y1 - y0) * 0.15, y1 * 0.1), 1.0);
    let (y0, y1) = ((y0 - margem).max(0.0), y1 + margem);
    let r = (y1 - y0) / 4.0;
    let e = 10f64.powf(r.log10().floor());
    let n = r / e;
    (y0, y1, (if n < 1.5 { 1.0 } else if n < 3.0 { 2.0 } else if n < 7.0 { 5.0 } else { 10.0 }) * e)
}

pub fn valores_grelha(y0: f64, y1: f64, passo: f64) -> Vec<f64> {
    let mut out = Vec::new();
    if passo > 0.0 && passo.is_finite() {
        let mut v = (y0 / passo).ceil() * passo;
        while v <= y1 && out.len() < 1000 {
            out.push(v);
            v += passo;
        }
    }
    out
}

/// Data nos extremos do eixo: `"01/2026"` em intervalos longos, senão `"5/01"`.
pub fn rotulo_data(ms: i64, longo: bool, z: &TimeZone) -> String {
    let d = dia(ms, z);
    if longo { format!("{:02}/{}", d.month(), d.year()) } else { format!("{}/{:02}", d.day(), d.month()) }
}

pub struct Desenho {
    pub escala: (f64, f64, f64),
    pub xs: Vec<f32>,
    pub ys: Vec<f32>,
    pub base: f32,
    /// (valor, y, texto)
    pub grelha: Vec<(f64, f32, String)>,
    /// x0, x1, x do texto da grelha, desvio vertical do texto
    pub medidas: (f32, f32, f32, f32),
    pub rotulos: (String, String, f32),
    pub marcadores: bool,
    pub recorde: Option<i32>,
    /// texto do último ponto, x, y
    pub ultimo: (String, f32, f32),
}
bin!(Desenho { escala, xs, ys, base, grelha, medidas, rotulos, marcadores, recorde, ultimo });

/// Posições e textos do gráfico de linhas; quem chama só desenha. None: sem espaço ou menos de 2 pontos.
pub fn desenhar(pontos: &[(i64, f64)], largura: f32, altura: f32, unidade: &str, com_recorde: bool, densidade: f32, z: &TimeZone) -> Option<Desenho> {
    if largura.is_nan() || largura <= 0.0 || pontos.len() < 2 {
        return None;
    }
    let [ml, mr, mt, mb] = [48.0f32, 18.0, 18.0, 30.0].map(|m| m * densidade);
    let (y0, y1, passo) = escala(pontos.iter().map(|p| p.1));
    let (u, x0) = (pontos[pontos.len() - 1], pontos[0].0);
    let dx = ou((u.0 - x0) as f64, 1.0);
    let (w, h) = (f64::from(largura), f64::from(altura));
    let (e, d, c, b) = (f64::from(ml), f64::from(mr), f64::from(mt), f64::from(mb));
    let px = |v: i64| (e + (w - e - d) * (v - x0) as f64 / dx) as f32;
    let py = |v: f64| (c + (h - c - b) * (1.0 - (v - y0) / (y1 - y0))) as f32;
    let xs: Vec<f32> = pontos.iter().map(|p| px(p.0)).collect();
    let ys: Vec<f32> = pontos.iter().map(|p| py(p.1)).collect();
    let longo = u.0 - x0 > 300 * DIA_MS;
    let topo = (1..pontos.len()).fold(0, |t, i| if pontos[i].1 >= pontos[t].1 { i } else { t });
    Some(Desenho {
        escala: (y0, y1, passo),
        base: (h - b) as f32,
        grelha: valores_grelha(y0, y1, passo).into_iter().map(|v| (v, py(v), fmt_n(v, 1))).collect(),
        medidas: (ml, (w - d) as f32, ml - 8.0 * densidade, 4.0 * densidade),
        rotulos: (rotulo_data(x0, longo, z), rotulo_data(u.0, longo, z), (h - f64::from(8.0 * densidade)) as f32),
        marcadores: pontos.len() <= 40,
        recorde: com_recorde.then_some(topo as i32),
        ultimo: (format!("{} {unidade}", fmt_n(u.1, 1)), xs[xs.len() - 1] - 8.0 * densidade, ys[ys.len() - 1] - 10.0 * densidade),
        xs,
        ys,
    })
}

// ---------- medidas corporais ----------

/// (rótulo, unidade), pela ordem do enum no Kotlin (`CampoMed`).
pub const CAMPOS_MED: [(&str, &str); 8] = [
    ("Peso", "kg"), ("Gordura", "%"), ("Cintura", "cm"), ("Peito", "cm"), ("Anca", "cm"), ("Braço", "cm"), ("Coxa", "cm"), ("Gémeo", "cm"),
];

impl Medida {
    pub fn valores(&self) -> [Option<f64>; 8] {
        [self.peso, self.gordura, self.cintura, self.peito, self.anca, self.braco, self.coxa, self.gemeo]
    }
    fn por(&mut self, v: [Option<f64>; 8]) {
        [self.peso, self.gordura, self.cintura, self.peito, self.anca, self.braco, self.coxa, self.gemeo] = v;
    }
}

/// Diferença entre os dois últimos registos com o campo: `"+0,5 desde 1/12/2026"`.
pub fn variacao(medidas: &[Medida], campo: usize, z: &TimeZone) -> String {
    let mut l = medidas.iter().rev().filter_map(|m| m.valores()[campo].map(|v| (v, m.data)));
    let (Some((u, _)), Some((p, data))) = (l.next(), l.next()) else { return String::new() };
    let d = u - p;
    if d == 0.0 {
        return "igual ao registo anterior".into();
    }
    format!("{}{} desde {}", if d > 0.0 { '+' } else { '−' }, fmt_n(d.abs(), 1), f_data_ano(data, z))
}

/// Campos registados pelo menos uma vez: (campo, último valor).
pub fn ultimos(medidas: &[Medida]) -> Vec<(u8, f64)> {
    (0..8u8).filter_map(|c| medidas.iter().rev().find_map(|m| m.valores()[c as usize]).map(|v| (c, v))).collect()
}

/// (campo, valor, rótulo com a variação)
pub fn mosaicos_medidas(medidas: &[Medida], z: &TimeZone) -> Vec<(u8, String, String)> {
    ultimos(medidas)
        .into_iter()
        .map(|(c, v)| {
            let rotulo = CAMPOS_MED[c as usize].0;
            let var = variacao(medidas, c as usize, z);
            (c, fmt_n(v, 1), if var.is_empty() { rotulo.into() } else { format!("{rotulo} · {var}") })
        })
        .collect()
}

/// `"Peso 72,4 kg · Cintura 80 cm · notas"`
pub fn texto_registo(m: &Medida) -> String {
    let mut l: Vec<String> =
        m.valores().iter().zip(CAMPOS_MED).filter_map(|(v, (r, u))| v.map(|v| format!("{r} {} {u}", fmt_n(v, 1)))).collect();
    if m.notas.is_empty() {
        return l.join(" · ");
    }
    if l.is_empty() {
        l.push(String::new());
    }
    l.push(m.notas.clone());
    l.join(" · ")
}

/// (título, texto por baixo, posição do registo com o peso)
pub fn cartao_medidas(medidas: &[Medida], z: &TimeZone) -> (String, String, Option<i32>) {
    match medidas.iter().enumerate().rev().find(|(_, m)| m.peso.is_some_and(|p| p != 0.0)) {
        None => ("Medidas".into(), "Regista o teu peso e as tuas medidas".into(), None),
        Some((i, m)) => {
            (format!("{} kg", fmt_kg(m.peso.unwrap_or(0.0))), format!("peso a {} · ver medidas", f_data_ano(m.data, z)), Some(i as i32))
        }
    }
}

/// Registo a partir do formulário. None: nenhum campo tem número.
pub fn criar_medida(id: String, dia: Option<i64>, notas: &str, textos: &[Option<String>], agora: i64, z: &TimeZone) -> Option<Medida> {
    let mut v = [None; 8];
    for (x, t) in v.iter_mut().zip(textos) {
        *x = t.as_deref().and_then(ler);
    }
    if v.iter().all(Option::is_none) {
        return None;
    }
    let data = dia.map_or(agora, |d| crate::datas::instante(crate::datas::de_epoch(d).at(12, 0, 0, 0), z));
    let mut m = Medida { id, data, notas: crate::texto::aparar(notas).into(), ..Default::default() };
    m.por(v);
    Some(m)
}
