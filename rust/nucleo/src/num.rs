//! Números como na app web: leitura tolerante (`num()`), formatação pt-PT e as particularidades do JavaScript.

/// Espaço não quebrável: separador de milhares do pt-PT.
pub const NBSP: char = '\u{a0}';

fn espaco_js(c: char) -> bool {
    c.is_whitespace() || c == '\u{feff}' || ('\u{1c}'..='\u{1f}').contains(&c)
}

/// Igual a `num()` da web: troca a primeira vírgula por ponto e lê o prefixo numérico como `parseFloat`.
pub fn ler(texto: &str) -> Option<f64> {
    let s = texto.replacen(',', ".", 1);
    let s = s.trim_start_matches(espaco_js);
    let b = s.as_bytes();
    let digitos = |mut i: usize| {
        while i < b.len() && b[i].is_ascii_digit() {
            i += 1;
        }
        i
    };
    let i0 = usize::from(matches!(b.first(), Some(b'+' | b'-')));
    let mut fim = digitos(i0);
    let inteiros = fim > i0;
    if b.get(fim) == Some(&b'.') {
        let f = digitos(fim + 1);
        if inteiros || f > fim + 1 {
            fim = f;
        } else {
            return None;
        }
    } else if !inteiros {
        return None;
    }
    if matches!(b.get(fim), Some(b'e' | b'E')) {
        let sinal = fim + 1 + usize::from(matches!(b.get(fim + 1), Some(b'+' | b'-')));
        let f = digitos(sinal);
        if f > sinal {
            fim = f;
        }
    }
    s[..fim].parse::<f64>().ok().filter(|v| v.is_finite())
}

/// Posições de cada `\d+([.,]\d+)?` do texto.
fn numeros(t: &str) -> impl Iterator<Item = f64> + '_ {
    let b = t.as_bytes();
    let mut i = 0;
    std::iter::from_fn(move || {
        while i < b.len() && !b[i].is_ascii_digit() {
            i += 1;
        }
        if i == b.len() {
            return None;
        }
        let ini = i;
        while i < b.len() && b[i].is_ascii_digit() {
            i += 1;
        }
        if matches!(b.get(i), Some(b'.' | b',')) && b.get(i + 1).is_some_and(u8::is_ascii_digit) {
            i += 1;
            while i < b.len() && b[i].is_ascii_digit() {
                i += 1;
            }
        }
        Some(ler(&t[ini..i]).unwrap_or(f64::NAN))
    })
}

/// Primeiro número de um texto: `"8-12"` → 8.
pub fn primeiro_num(t: &str) -> Option<f64> {
    numeros(t).next().filter(|v| !v.is_nan())
}

/// Maior número de um texto: `"8-12"` → 12.
pub fn topo_alvo(t: &str) -> Option<f64> {
    numeros(t).filter(|v| !v.is_nan()).reduce(f64::max)
}

/// `Math.round(x)` do JavaScript: metades para +∞, com -0 em [-0,5; 0).
pub fn arredondar(x: f64) -> f64 {
    if !x.is_finite() {
        return x;
    }
    let f = x.floor();
    let r = if x - f >= 0.5 { f + 1.0 } else { f };
    if r == 0.0 && x.is_sign_negative() { -0.0 } else { r }
}

pub fn arredondar_int(x: f64) -> i64 {
    arredondar(x) as i64
}

pub fn arredondar2(x: f64) -> f64 {
    arredondar(x * 100.0) / 100.0
}

/// Algarismos da representação decimal mais curta de `n > 0` e a posição da vírgula: valor = 0,d₁d₂… × 10^e.
fn decimal(n: f64) -> (Vec<u8>, i32) {
    let s = format!("{n:e}");
    let (m, e) = s.split_once('e').expect("notação científica");
    (m.bytes().filter(|c| *c != b'.').collect(), e.parse::<i32>().expect("expoente") + 1)
}

/// Igual a `String(n)` em JavaScript.
pub fn js(n: f64) -> String {
    if n.is_nan() {
        return "NaN".into();
    }
    if n.is_infinite() {
        return if n > 0.0 { "Infinity" } else { "-Infinity" }.into();
    }
    if n == 0.0 {
        return "0".into();
    }
    if n.fract() == 0.0 && n.abs() < 1e15 {
        return (n as i64).to_string();
    }
    let (dig, e) = decimal(n.abs());
    let dig = String::from_utf8(dig).expect("ascii");
    let k = dig.len() as i32;
    let zeros = |n: i32| "0".repeat(n as usize);
    let corpo = if (k..=21).contains(&e) {
        dig + &zeros(e - k)
    } else if (1..=21).contains(&e) {
        let (a, b) = dig.split_at(e as usize);
        format!("{a}.{b}")
    } else if (-5..=0).contains(&e) {
        format!("0.{}{dig}", zeros(-e))
    } else {
        let exp = e - 1;
        let mant = if k == 1 { dig } else { format!("{}.{}", &dig[..1], &dig[1..]) };
        format!("{mant}e{}{}", if exp >= 0 { '+' } else { '-' }, exp.abs())
    };
    if n < 0.0 { format!("-{corpo}") } else { corpo }
}

/// `toLocaleString('pt-PT')`: até 3 casas, vírgula, milhares com U+00A0 só a partir de 10 000.
fn pt(v: f64) -> String {
    if v.is_nan() {
        return "NaN".into();
    }
    if v.is_infinite() {
        return if v > 0.0 { "∞" } else { "-∞" }.into();
    }
    let (mut dig, mut e) = if v == 0.0 { (Vec::new(), 0) } else { decimal(v.abs()) };
    let manter = e + 3; // algarismos até às milésimas
    if (dig.len() as i32) > manter {
        if manter < 0 {
            dig.clear();
        } else {
            let m = manter as usize;
            let sobe = dig[m] >= b'5';
            dig.truncate(m);
            if sobe {
                let mut i = m;
                loop {
                    if i == 0 {
                        dig.insert(0, b'1');
                        e += 1;
                        break;
                    }
                    i -= 1;
                    if dig[i] == b'9' {
                        dig[i] = b'0';
                    } else {
                        dig[i] += 1;
                        break;
                    }
                }
            }
        }
    }
    let mut s = String::with_capacity(16);
    if v.is_sign_negative() {
        s.push('-');
    }
    let alg = |i: i32| if i >= 0 { dig.get(i as usize).copied().unwrap_or(b'0') as char } else { '0' };
    if e <= 0 {
        s.push('0');
    } else {
        for i in 0..e {
            if e >= 5 && i > 0 && (e - i) % 3 == 0 {
                s.push(NBSP);
            }
            s.push(alg(i));
        }
    }
    let n_frac = (0..3).rev().find(|j| alg(e + j) != '0').map_or(0, |j| j + 1);
    if n_frac > 0 {
        s.push(',');
        for j in 0..n_frac {
            s.push(alg(e + j));
        }
    }
    s
}

/// Igual a `fmtN(n, casas)` da web: `Math.round(n*10^d)/10^d` em pt-PT.
pub fn fmt_n(n: f64, casas: i32) -> String {
    let f = 10f64.powi(casas);
    pt(arredondar(n * f) / f)
}

/// Igual a `fmtKg(n)`: uma casa, com espaço normal nos milhares.
pub fn fmt_kg(n: f64) -> String {
    fmt_n(n, 1).replace(NBSP, " ")
}

/// Valor opcional diferente de zero (como `v || null` em JavaScript).
pub fn nz(v: Option<f64>) -> Option<f64> {
    v.filter(|x| *x != 0.0 && !x.is_nan())
}

#[cfg(test)]
mod testes {
    use super::*;

    #[test]
    fn leitura() {
        for (t, v) in [("12,5", 12.5), ("  12abc", 12.0), ("1,2,3", 1.2), (".5", 0.5), ("-3.", -3.0), ("1e3", 1000.0), ("1e", 1.0), ("\u{feff}7", 7.0)] {
            assert_eq!(ler(t), Some(v), "{t}");
        }
        for t in ["", "abc", ".", "-", "1e999", ",", "+.e1"] {
            assert_eq!(ler(t), None, "{t}");
        }
        assert_eq!((primeiro_num("8-12"), topo_alvo("8-12"), topo_alvo("máx"), primeiro_num("a 2,5 b")), (Some(8.0), Some(12.0), None, Some(2.5)));
    }

    #[test]
    fn formatos() {
        let n = |x: f64| fmt_n(x, 2).replace(NBSP, "_");
        assert_eq!(n(1234.5), "1234,5");
        assert_eq!(n(12345.0), "12_345");
        assert_eq!(n(1234567.891), "1_234_567,89");
        assert_eq!(n(0.0), "0");
        assert_eq!(n(-0.001), "-0");
        assert_eq!(n(0.005), "0,01");
        assert_eq!(n(999.999), "1000");
        assert_eq!(n(0.07), "0,07");
        assert_eq!(fmt_n(1.0005, 4), "1,001");
        assert_eq!(fmt_n(1.0015, 4), "1,002");
        assert_eq!(fmt_n(9.9996, 4), "10");
        assert_eq!(fmt_n(0.0004, 4), "0");
        assert_eq!(fmt_kg(12345.67), "12 345,7");
        for (x, t) in [(8.0, "8"), (8.5, "8.5"), (1e21, "1e+21"), (1.5e-7, "1.5e-7"), (0.000001, "0.000001"), (-2.25, "-2.25"), (1e20, "100000000000000000000"), (123456789012345680.0, "123456789012345680")] {
            assert_eq!(js(x), t);
        }
    }
}
