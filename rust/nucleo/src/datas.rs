//! Datas e durações como a app web as escreve em pt-PT (`Intl.DateTimeFormat('pt-PT', …)`), no fuso indicado.

use std::collections::HashMap;
use std::sync::Mutex;

use jiff::Timestamp;
use jiff::civil::{Date, DateTime};
use jiff::tz::{Offset, TimeZone};

use crate::num::arredondar_int;

pub const DIA_MS: i64 = 86_400_000;
const DIA_CURTO: [&str; 7] = ["segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo"];
const DIA_LONGO: [&str; 7] = ["segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado", "domingo"];
pub const MESES: [&str; 12] = [
    "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
];

/// Fuso pelo identificador do Android/JVM: nome IANA, `Z`/`UTC`/`GMT` ou desvio fixo (`+01:00`, `GMT+1`).
/// Desconhecido → UTC.
pub fn zona(id: &str) -> TimeZone {
    static CACHE: Mutex<Option<HashMap<String, TimeZone>>> = Mutex::new(None);
    let mut c = CACHE.lock().unwrap_or_else(|e| e.into_inner());
    let m = c.get_or_insert_with(HashMap::new);
    if let Some(z) = m.get(id) {
        return z.clone();
    }
    let z = desvio(id).or_else(|| TimeZone::get(id).ok()).unwrap_or(TimeZone::UTC);
    m.insert(id.to_owned(), z.clone());
    z
}

/// Desvio fixo em segundos: `Z`, `+HH`, `+HH:MM`, `+HHMM`, com ou sem prefixo `UTC`/`GMT`/`UT`.
pub fn segundos_desvio(id: &str) -> Option<i32> {
    let r = id.strip_prefix("UTC").or_else(|| id.strip_prefix("GMT")).or_else(|| id.strip_prefix("UT")).unwrap_or(id);
    if (r.is_empty() && r.len() != id.len()) || r.eq_ignore_ascii_case("z") {
        return Some(0);
    }
    let sinal = match r.as_bytes().first()? {
        b'+' => 1,
        b'-' => -1,
        _ => return None,
    };
    let d: String = r[1..].chars().filter(|c| *c != ':').collect();
    if !d.bytes().all(|c| c.is_ascii_digit()) {
        return None;
    }
    let (h, m) = match d.len() {
        1 | 2 => (d.parse::<i32>().ok()?, 0),
        4 | 6 => (d[..2].parse::<i32>().ok()?, d[2..4].parse::<i32>().ok()?),
        _ => return None,
    };
    (h <= 18 && m < 60).then_some(sinal * (h * 3600 + m * 60))
}

fn desvio(id: &str) -> Option<TimeZone> {
    Some(match segundos_desvio(id)? {
        0 => TimeZone::UTC,
        s => TimeZone::fixed(Offset::from_seconds(s).ok()?),
    })
}

pub fn local(ms: i64, z: &TimeZone) -> DateTime {
    let t = Timestamp::from_millisecond(ms).unwrap_or(if ms < 0 { Timestamp::MIN } else { Timestamp::MAX });
    z.to_datetime(t)
}

/// Hora local → instante (ms). Numa hora que não existe (mudança da hora) avança; numa repetida usa a primeira.
pub fn instante(d: DateTime, z: &TimeZone) -> i64 {
    z.to_ambiguous_timestamp(d).compatible().map_or(0, |t| t.as_millisecond())
}

pub fn dia(ms: i64, z: &TimeZone) -> Date {
    local(ms, z).date()
}

pub fn inicio_dia(d: Date, z: &TimeZone) -> i64 {
    instante(d.at(0, 0, 0, 0), z)
}

/// 0 = segunda … 6 = domingo.
pub fn dia_semana(d: Date) -> i64 {
    i64::from(d.weekday().to_monday_zero_offset())
}

pub fn mais_dias(d: Date, n: i64) -> Date {
    de_epoch(epoch(d) + n)
}

pub fn segunda_de(d: Date) -> Date {
    mais_dias(d, -dia_semana(d))
}

/// Dias desde 1970-01-01 (como `LocalDate.toEpochDay`).
pub fn epoch(d: Date) -> i64 {
    let (a, m) = (i64::from(d.year()), i64::from(d.month()));
    dias_civis(a, m, i64::from(d.day()))
}

/// Dias desde 1970-01-01 de uma data civil (algoritmo de Howard Hinnant).
pub fn dias_civis(ano: i64, mes: i64, dia: i64) -> i64 {
    let a = if mes <= 2 { ano - 1 } else { ano };
    let era = a.div_euclid(400);
    let yoe = a - era * 400;
    let doy = (153 * (if mes > 2 { mes - 3 } else { mes + 9 }) + 2) / 5 + dia - 1;
    era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
}

pub fn de_epoch(dias: i64) -> Date {
    let ms = dias.saturating_mul(DIA_MS);
    local(ms, &TimeZone::UTC).date()
}

pub fn f_data(ms: i64, z: &TimeZone) -> String {
    let d = dia(ms, z);
    format!("{}, {}/{:02}", DIA_CURTO[dia_semana(d) as usize], d.day(), d.month())
}

pub fn f_data_ano(ms: i64, z: &TimeZone) -> String {
    let d = dia(ms, z);
    format!("{}/{:02}/{}", d.day(), d.month(), d.year())
}

pub fn f_mes(ms: i64, z: &TimeZone) -> String {
    let d = dia(ms, z);
    format!("{} de {}", MESES[d.month() as usize - 1], d.year())
}

pub fn f_hora(ms: i64, z: &TimeZone) -> String {
    let d = local(ms, z);
    format!("{:02}:{:02}", d.hour(), d.minute())
}

pub fn f_hora_seg(ms: i64, z: &TimeZone) -> String {
    let d = local(ms, z);
    format!("{:02}:{:02}:{:02}", d.hour(), d.minute(), d.second())
}

pub fn f_hoje(ms: i64, z: &TimeZone) -> String {
    let d = dia(ms, z);
    format!("{}, {} de {}", DIA_LONGO[dia_semana(d) as usize], d.day(), MESES[d.month() as usize - 1])
}

pub fn fmt_dur(ms: i64) -> String {
    let m = arredondar_int(ms as f64 / 60_000.0).max(0);
    if m < 60 { format!("{m} min") } else { format!("{} h {:02} min", m / 60, m % 60) }
}

pub fn fmt_relogio(ms: i64) -> String {
    let s = ms.div_euclid(1000).max(0);
    let (h, m, s) = (s / 3600, s / 60 % 60, s % 60);
    if h > 0 { format!("{h}:{m:02}:{s:02}") } else { format!("{m}:{s:02}") }
}

pub fn fmt_desc(seg: i32) -> String {
    if seg == 0 { "sem descanso".into() } else { format!("{}:{:02}", seg.div_euclid(60), seg % 60) }
}

/// 00:00 local da segunda-feira da semana de `ms`.
pub fn semana(ms: i64, z: &TimeZone) -> i64 {
    inicio_dia(segunda_de(dia(ms, z)), z)
}

/// `AAAA-MM-DDTHH:MM` local.
pub fn dt_local(ms: i64, z: &TimeZone) -> String {
    let d = local(ms, z);
    format!("{:04}-{:02}-{:02}T{:02}:{:02}", d.year(), d.month(), d.day(), d.hour(), d.minute())
}

/// `AAAA-MM-DD HH:MM` local.
pub fn iso_minutos(ms: i64, z: &TimeZone) -> String {
    dt_local(ms, z).replace('T', " ")
}

/// `AAAA-MM-DD` local.
pub fn iso_dia(ms: i64, z: &TimeZone) -> String {
    dt_local(ms, z)[..10].to_owned()
}

/// Inverso de [`dt_local`] (aceita também `:SS` e fração); inválido → None.
pub fn ler_dt_local(t: &str, z: &TimeZone) -> Option<i64> {
    let b = t.as_bytes();
    if b.len() < 16 || b[4] != b'-' || b[7] != b'-' || b[10] != b'T' || b[13] != b':' || (b.len() > 16 && b[16] != b':') || t.ends_with(':') {
        return None;
    }
    t.parse::<DateTime>().ok().filter(|_| !t.contains(['Z', '[', '+'])).map(|d| instante(d, z))
}

#[cfg(test)]
mod testes {
    use super::*;

    #[test]
    fn lisboa_e_mudanca_da_hora() {
        let z = zona("Europe/Lisbon");
        let ms = ler_dt_local("2026-07-06T08:05", &z).unwrap();
        assert_eq!(ms, 1_783_321_500_000);
        assert_eq!((f_data(ms, &z), f_data_ano(ms, &z), f_hora(ms, &z)), ("segunda, 6/07".into(), "6/07/2026".into(), "08:05".into()));
        assert_eq!(f_hoje(ms, &z), "segunda-feira, 6 de julho");
        // 29/03/2026 01:30 não existe em Lisboa: avança para as 02:30
        assert_eq!(dt_local(ler_dt_local("2026-03-29T01:30", &z).unwrap(), &z), "2026-03-29T02:30");
        assert_eq!(dt_local(semana(ler_dt_local("2026-03-29T12:00", &z).unwrap(), &z), &z), "2026-03-23T00:00");
        assert_eq!(segundos_desvio("GMT+1"), Some(3600));
        assert_eq!(segundos_desvio("-03:30"), Some(-12600));
        assert_eq!(segundos_desvio("Europe/Lisbon"), None);
        for d in [-800_000, -1, 0, 59, 60, 20_000, 100_000] {
            assert_eq!(epoch(de_epoch(d)), d);
        }
        assert_eq!(ler_dt_local("2026-07-06", &z), None);
        assert_eq!(ler_dt_local("2026-13-06T08:05", &z), None);
    }
}
