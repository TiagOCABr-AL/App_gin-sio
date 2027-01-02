//! Importação do `workouts.csv` do Hevy, com os mesmos identificadores que a app web: importar outra vez atualiza, não duplica.

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, LazyLock};

use indexmap::IndexMap;
use jiff::tz::TimeZone;
use regex_lite::{Captures, Regex};

use crate::biblioteca::{Catalogo, id_hevy};
use crate::datas::{DIA_MS, dias_civis, instante, local, segundos_desvio};
use crate::modelo::{Definicoes, ExRotina, ExTreino, Exercicio, Serie, TipoEx, TipoSerie, Treino};
use crate::num::{arredondar, js, ler, nz};
use crate::regras::analise::Analise;
use crate::regras::{NovoId, supersets};
use crate::texto::{resumo_hash, slug};

// ---------- CSV ----------

/// Cabeçalho e linhas (células em falta contam como vazias).
pub struct Tabela {
    pub cab: Vec<String>,
    pub linhas: Vec<Vec<String>>,
}

fn aparar(t: &str) -> &str {
    t.trim_matches(|c: char| c == '\u{feff}' || (c.is_whitespace() && c != '\u{85}'))
}

/// RFC 4180 tolerante: aspas em qualquer ponto, qualquer fim de linha. Linhas com uma só célula são ignoradas.
pub fn ler_csv(texto: &str) -> Tabela {
    let mut linhas: Vec<Vec<String>> = Vec::new();
    let (mut campo, mut linha, mut aspas) = (String::new(), Vec::new(), false);
    let mut it = texto.chars().peekable();
    while let Some(c) = it.next() {
        match c {
            '"' if aspas => {
                if it.next_if_eq(&'"').is_some() { campo.push('"') } else { aspas = false }
            }
            c if aspas => campo.push(c),
            '"' => aspas = true,
            ',' => linha.push(std::mem::take(&mut campo)),
            '\n' | '\r' => {
                if c == '\r' {
                    it.next_if_eq(&'\n');
                }
                linha.push(std::mem::take(&mut campo));
                linhas.push(std::mem::take(&mut linha));
            }
            c => campo.push(c),
        }
    }
    if !campo.is_empty() || !linha.is_empty() {
        linha.push(campo);
        linhas.push(linha);
    }
    if linhas.is_empty() {
        return Tabela { cab: Vec::new(), linhas };
    }
    let cab = linhas.remove(0).iter().map(|h| aparar(h).to_owned()).collect();
    linhas.retain(|l| l.len() > 1);
    Tabela { cab, linhas }
}

// ---------- datas ----------

struct Expressoes {
    mes_dia: Regex,
    dia_mes: Regex,
    iso: Regex,
    iso_solto: Regex,
    eua: Regex,
}
static RE: LazyLock<Expressoes> = LazyLock::new(|| {
    // como o \s do JavaScript (o Hevy pode pôr U+202F antes de AM/PM)
    let e = "[\\t\\n\u{b}\u{c}\\r \u{a0}\u{1680}\u{2000}-\u{200a}\u{2028}\u{2029}\u{202f}\u{205f}\u{3000}\u{feff}]";
    let re = |t: &str| Regex::new(&t.replace('~', e)).expect("expressão válida");
    Expressoes {
        mes_dia: re(r"([A-Za-z]{3})[a-z]*\.?~+(\d{1,2}),?~+(\d{4}),?~+(\d{1,2}):(\d{2})~*([AaPp][Mm])?"),
        dia_mes: re(r"(\d{1,2})~+([A-Za-z]{3})[a-z]*\.?~+(\d{4}),?~+(\d{1,2}):(\d{2})~*([AaPp][Mm])?"),
        iso: re(r"^([+-]\d{6}|\d{4})(?:-(\d{2})(?:-(\d{2}))?)?(?:[Tt](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d+))?)?)?([Zz]|[+-]\d{2}:\d{2})?$"),
        iso_solto: re(r"^(\d{4})-(\d{1,2})-(\d{1,2})(?:[ Tt](\d{1,2}):(\d{2})(?::(\d{2})(?:\.(\d+))?)?(?: *([AaPp][Mm]))?)? *([Zz]|[+-]\d{2}:?\d{2})?$"),
        eua: re(r"^(\d{1,2})/(\d{1,2})/(\d{4})(?: +(\d{1,2}):(\d{2})(?::(\d{2}))?(?: *([AaPp][Mm]))?)?$"),
    }
});

/// Mês (1–12) pelas 3 primeiras letras, em inglês ou português.
fn mes(t: &str) -> Option<i64> {
    Some(match t.to_ascii_lowercase().as_str() {
        "jan" => 1,
        "feb" | "fev" => 2,
        "mar" => 3,
        "apr" | "abr" => 4,
        "may" | "mai" => 5,
        "jun" => 6,
        "jul" => 7,
        "aug" | "ago" => 8,
        "sep" | "set" => 9,
        "oct" | "out" => 10,
        "nov" => 11,
        "dec" | "dez" => 12,
        _ => return None,
    })
}

fn hora12(h: i64, ap: &str) -> i64 {
    match ap.to_ascii_lowercase().as_str() {
        "pm" if h < 12 => h + 12,
        "am" if h == 12 => 0,
        _ => h,
    }
}

/// Grupo `i` como número (`padrao` se vazio).
fn g(c: &Captures, i: usize, padrao: i64) -> i64 {
    txt(c, i).parse().unwrap_or(padrao)
}
fn txt<'a>(c: &Captures<'a>, i: usize) -> &'a str {
    c.get(i).map_or("", |m| m.as_str())
}

enum Fuso<'a> {
    Local(&'a TimeZone),
    /// segundos a leste de Greenwich
    Fixo(i32),
}

/// `new Date(ano, mês, dia, …)`: valores a mais transbordam para a unidade seguinte.
fn data_ms(ano: i64, mes: i64, dia: i64, ms_dia: i64, f: &Fuso) -> Option<i64> {
    let ms = dias_civis(ano, mes, 1) + dia - 1;
    let ms = ms * DIA_MS + ms_dia;
    match f {
        Fuso::Fixo(s) => Some(ms - i64::from(*s) * 1000),
        Fuso::Local(z) => (-9999..=9999).contains(&ano).then(|| instante(local(ms, &TimeZone::UTC), z)),
    }
}

fn fuso<'a>(t: &str, z: &'a TimeZone) -> Option<Fuso<'a>> {
    if t.is_empty() { Some(Fuso::Local(z)) } else { segundos_desvio(t).map(Fuso::Fixo) }
}

fn ms_do_dia(h: i64, mi: i64, s: i64, fracao: &str) -> i64 {
    let ms: i64 = format!("{fracao:0<3}")[..3].parse().unwrap_or(0);
    ((h * 60 + mi) * 60 + s) * 1000 + ms
}

/// `Nov 26, 2026, 7:06 AM`, `26 Nov 2026, 07:06`, ISO 8601 (só data = UTC), `AAAA-MM-DD HH:MM[:SS]` ou `MM/DD/AAAA HH:MM`.
pub fn data(t: &str, z: &TimeZone) -> Option<i64> {
    let ingles = RE.mes_dia.captures(t).map(|c| (c, 2, 1)).or_else(|| RE.dia_mes.captures(t).map(|c| (c, 1, 2)));
    if let Some((c, d, m)) = ingles {
        let ano = g(&c, 3, 0);
        let ano = if ano < 100 { 1900 + ano } else { ano };
        let h = hora12(g(&c, 4, 0), txt(&c, 6));
        return data_ms(ano, mes(txt(&c, m))?, g(&c, d, 1), ms_do_dia(h, g(&c, 5, 0), 0, ""), &Fuso::Local(z));
    }
    let valida = |m: i64, d: i64, h: i64, mi: i64, s: i64| (1..=12).contains(&m) && (1..=31).contains(&d) && h <= 24 && mi < 60 && s < 60;
    if let Some(c) = RE.iso.captures(t) {
        let (m, d, h, mi, s) = (g(&c, 2, 1), g(&c, 3, 1), g(&c, 4, 0), g(&c, 5, 0), g(&c, 6, 0));
        let no_dia = ms_do_dia(h, mi, s, txt(&c, 7));
        if !valida(m, d, h, mi, s) || no_dia > DIA_MS {
            return None;
        }
        let so_data = c.get(4).is_none() && c.get(8).is_none();
        let f = if so_data { Fuso::Fixo(0) } else { fuso(txt(&c, 8), z)? };
        return data_ms(g(&c, 1, 0), m, d, no_dia, &f);
    }
    if let Some(c) = RE.iso_solto.captures(t) {
        let (m, d, h, mi, s) = (g(&c, 2, 1), g(&c, 3, 1), hora12(g(&c, 4, 0), txt(&c, 8)), g(&c, 5, 0), g(&c, 6, 0));
        return if valida(m, d, h, mi, s) { data_ms(g(&c, 1, 0), m, d, ms_do_dia(h, mi, s, txt(&c, 7)), &fuso(txt(&c, 9), z)?) } else { None };
    }
    let c = RE.eua.captures(t)?;
    let (m, d, h, mi, s) = (g(&c, 1, 1), g(&c, 2, 1), hora12(g(&c, 4, 0), txt(&c, 7)), g(&c, 5, 0), g(&c, 6, 0));
    if valida(m, d, h, mi, s) { data_ms(g(&c, 3, 0), m, d, ms_do_dia(h, mi, s, ""), &Fuso::Local(z)) } else { None }
}

// ---------- conversão ----------

pub fn id_exercicio(titulo: &str) -> String {
    id_hevy(titulo).unwrap_or_else(|| format!("c-hevy-{}", slug(titulo)))
}

pub struct Conversao {
    /// Pela ordem em que aparecem no ficheiro.
    pub treinos: Vec<Treino>,
    /// Exercícios a criar.
    pub novos: Vec<Exercicio>,
    pub ignoradas: i32,
}

pub fn converter(tab: &Tabela, existentes: &HashSet<&str>, z: &TimeZone, novo: NovoId) -> Conversao {
    let col = |nome: &str| tab.cab.iter().rposition(|c| c == nome);
    let c = [
        "start_time", "exercise_title", "title", "end_time", "description", "superset_id", "exercise_notes", "weight_kg", "reps", "distance_km",
        "duration_seconds", "rpe", "set_type",
    ]
    .map(col);
    // (treino, título do último exercício)
    let mut treinos: IndexMap<String, (Treino, String)> = IndexMap::new();
    let mut novos: IndexMap<String, (String, Vec<Serie>)> = IndexMap::new();
    let mut ignoradas = 0;
    for l in &tab.linhas {
        let v = |i: usize| c[i].and_then(|k| l.get(k)).map_or("", String::as_str);
        let titulo = aparar(v(1));
        let Some(ini) = data(v(0), z).filter(|d| *d != 0 && !titulo.is_empty()) else {
            ignoradas += 1;
            continue;
        };
        let chave = format!("{}|{}", v(2), v(0));
        let (t, ultimo) = treinos.entry(chave).or_insert_with_key(|chave| {
            let fim = data(v(3), z).filter(|d| *d != 0).unwrap_or(ini + 3_600_000);
            let t = Treino {
                id: format!("h{}", resumo_hash(chave)),
                nome: aparar(if v(2).is_empty() { "Treino" } else { v(2) }).into(),
                inicio: ini,
                fim: Some(fim.max(ini + 60_000)),
                notas: v(4).into(),
                importado: Some("hevy".into()),
                ..Default::default()
            };
            (t, String::new())
        });
        let ex_id = id_exercicio(titulo);
        if ex_id.starts_with("c-hevy-") && !existentes.contains(ex_id.as_str()) && !novos.contains_key(&ex_id) {
            novos.insert(ex_id.clone(), (titulo.into(), Vec::new()));
        }
        let ss = (!v(5).is_empty()).then(|| format!("h{}", v(5)));
        if t.exercicios.last().is_none_or(|e| *ultimo != titulo || e.ss != ss) {
            *ultimo = titulo.into();
            t.exercicios.push(ExTreino { ex_id: ex_id.clone(), nota: v(6).into(), ss, descanso: Some(90), ..Default::default() });
        }
        let (km, seg) = (nz(ler(v(9))), nz(ler(v(10))));
        let s = Serie {
            tipo: match v(12) { "warmup" => TipoSerie::A, "failure" => TipoSerie::F, "dropset" => TipoSerie::D, _ => TipoSerie::N },
            feito: Some(true),
            kg: nz(ler(v(7))),
            reps: ler(v(8)),
            km,
            min: km.and(seg).map(|s| arredondar(s / 6.0) / 10.0),
            seg: if km.is_none() { seg } else { None },
            rpe: nz(ler(v(11))),
            nota: None,
        };
        if let Some(n) = novos.get_mut(&ex_id) {
            n.1.push(s.clone());
        }
        t.exercicios.last_mut().expect("acabado de juntar").series.push(s);
    }
    let novos = novos
        .into_iter()
        .map(|(id, (nome, a))| {
            let tem = |v: Option<f64>| nz(v).is_some();
            let tipo = if a.iter().any(|s| tem(s.km)) {
                TipoEx::Dist
            } else if a.iter().any(|s| tem(s.seg) && !tem(s.reps)) {
                TipoEx::Tempo
            } else if a.iter().all(|s| tem(s.kg)) {
                TipoEx::Kg
            } else {
                TipoEx::Pc
            };
            Exercicio { id, nome, tipo, ..Default::default() }
        })
        .collect();
    let treinos = treinos
        .into_values()
        .map(|(mut t, _)| {
            supersets::normalizar(&mut t.exercicios, novo);
            t
        })
        .collect();
    Conversao { treinos, novos, ignoradas }
}

pub struct Resumo {
    pub repetidos: i32,
    pub exercicios: i32,
    pub series: i32,
    pub inicio: i64,
    pub fim: i64,
    /// Posições dos treinos sugeridos para rotinas: um por nome, dos últimos 60 dias, mais recente primeiro.
    pub sugestoes: Vec<i32>,
}

pub fn resumir(treinos: &[Treino], ids: &HashSet<&str>, nomes_rotinas: &HashSet<&str>) -> Resumo {
    let (mut ex_ids, mut series) = (HashSet::new(), 0);
    for e in treinos.iter().flat_map(|t| &t.exercicios) {
        ex_ids.insert(e.ex_id.as_str());
        series += e.series.len() as i32;
    }
    let inicios = treinos.iter().map(|t| t.inicio);
    let (inicio, fim) = (inicios.clone().min().unwrap_or(0), inicios.max().unwrap_or(0));
    let mut ordem: Vec<usize> = (0..treinos.len()).collect();
    ordem.sort_by_key(|i| std::cmp::Reverse(treinos[*i].inicio));
    let mut vistos: HashSet<&str> = nomes_rotinas.clone();
    let sugestoes = ordem
        .into_iter()
        .filter(|i| treinos[*i].inicio > fim - 60 * DIA_MS && vistos.insert(&treinos[*i].nome))
        .map(|i| i as i32)
        .collect();
    Resumo {
        repetidos: treinos.iter().filter(|t| ids.contains(t.id.as_str())).count() as i32,
        exercicios: ex_ids.len() as i32,
        series,
        inicio,
        fim,
        sugestoes,
    }
}

/// Nº de recordes de cada treino importado, contra o histórico já junto.
pub fn recordes_importados(importados: &[Arc<Treino>], novos: Vec<Arc<Exercicio>>, atuais: Vec<Arc<Treino>>, mut exercicios: Vec<Arc<Exercicio>>) -> (Vec<i32>, Arc<Catalogo>) {
    exercicios.extend(novos);
    let ids: HashSet<&str> = importados.iter().map(|t| t.id.as_str()).collect();
    let mut todos: Vec<Arc<Treino>> = atuais.into_iter().filter(|t| !ids.contains(t.id.as_str())).collect();
    todos.extend(importados.iter().cloned());
    let cat = Arc::new(Catalogo::novo(exercicios));
    let a = Analise::nova(todos, &[], Definicoes::default(), cat.clone());
    (importados.iter().map(|t| a.recordes(t).len() as i32).collect(), cat)
}

/// Exercícios de uma rotina criada a partir de um treino importado.
pub fn para_rotina(t: &Treino, cat: &Catalogo) -> Vec<ExRotina> {
    t.exercicios
        .iter()
        .map(|e| {
            let trabalho = e.series.iter().filter(|s| !s.aquec()).count();
            let u = e.series.iter().find(|s| s.tipo == TipoSerie::N).or(e.series.iter().find(|s| !s.aquec())).or(e.series.first());
            ExRotina {
                ex_id: e.ex_id.clone(),
                series: if trabalho > 0 { trabalho } else { e.series.len() } as i32,
                reps: u.and_then(|u| u.reps.or(u.seg)).map_or(String::new(), js),
                kg: u.and_then(|u| u.kg).filter(|_| cat.ex(&e.ex_id).tipo == TipoEx::Kg),
                descanso: 90,
                ss: e.ss.clone(),
            }
        })
        .collect()
}

/// Linhas dadas como mapas (nome da coluna → valor).
pub fn tabela_de_mapas(linhas: Vec<Vec<(String, String)>>) -> Tabela {
    let mut pos: HashMap<String, usize> = HashMap::new();
    let mut cab = Vec::new();
    let linhas = linhas
        .into_iter()
        .map(|l| {
            let mut v: Vec<String> = Vec::new();
            for (k, x) in l {
                let i = *pos.entry(k).or_insert_with_key(|k| {
                    cab.push(k.clone());
                    cab.len() - 1
                });
                if v.len() <= i {
                    v.resize(i + 1, String::new());
                }
                v[i] = x;
            }
            v
        })
        .collect();
    Tabela { cab, linhas }
}
