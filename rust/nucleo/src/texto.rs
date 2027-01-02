//! Textos: ordem alfabética portuguesa, pesquisa sem acentos e identificadores a partir de nomes.

use std::cmp::Ordering;

use unicode_normalization::UnicodeNormalization;
use unicode_normalization::char::is_combining_mark;

/// Como o `trim()` do Kotlin.
pub fn aparar(t: &str) -> &str {
    t.trim_matches(|c: char| c.is_whitespace() || ('\u{1c}'..='\u{1f}').contains(&c))
}

/// Minúsculas e sem acentos: `"Elevação"` → `"elevacao"`.
pub fn sem_acentos(t: &str) -> String {
    if t.is_ascii() {
        return t.to_ascii_lowercase();
    }
    t.to_lowercase().nfd().filter(|c| !is_combining_mark(*c)).collect()
}

/// Como na web: minúsculas sem acentos, o que não é `[a-z0-9]` vira `-`, no máximo 50 caracteres.
pub fn slug(t: &str) -> String {
    let mut s = String::new();
    let mut hifen = false;
    for c in sem_acentos(t).chars() {
        if c.is_ascii_lowercase() || c.is_ascii_digit() {
            if std::mem::take(&mut hifen) && !s.is_empty() {
                s.push('-');
            }
            s.push(c);
        } else {
            hifen = true;
        }
    }
    s.truncate(50);
    s
}

/// djb2 de 32 bits sobre UTF-16, em base 36 (`resumoHash` da web).
pub fn resumo_hash(t: &str) -> String {
    let mut h = 5381u32;
    for c in t.encode_utf16() {
        h = h.wrapping_mul(33) ^ u32::from(c);
    }
    let mut s = Vec::new();
    loop {
        s.push(b"0123456789abcdefghijklmnopqrstuvwxyz"[(h % 36) as usize]);
        h /= 36;
        if h == 0 {
            break;
        }
    }
    s.reverse();
    String::from_utf8(s).expect("ascii")
}

// ---------- ordem alfabética ----------

/// Ordem dos caracteres que não são letras latinas, como no CLDR (o que os browsers e o Android usam).
const ORDEM: &str = "_-‐‑‒–—,;:!¡?¿.…·'‘’‚\"“”„«»()[]{}§¶@*/\\&#%†‡•`´^¯¨°©®+±÷×<=>¬|¦~¤¢$£¥€0123456789abcdefghijklmnopqrstuvwxyz";

/// Chave de ordenação: compara primeiro as letras, depois os acentos e por fim maiúsculas/minúsculas.
#[derive(Clone, PartialEq, Eq, PartialOrd, Ord)]
pub struct Chave {
    letras: Vec<u32>,
    acentos: Vec<u32>,
    caixa: Vec<u8>,
}

pub fn chave(t: &str) -> Chave {
    let mut k = Chave { letras: Vec::with_capacity(t.len()), acentos: Vec::new(), caixa: Vec::with_capacity(t.len()) };
    let mut por = |base: char, acento: u32, maiuscula: bool| {
        let p = if base.is_ascii_alphanumeric() {
            300 + u32::from(base as u8)
        } else if base.is_whitespace() {
            1
        } else {
            ORDEM.chars().position(|c| c == base).map_or(1000 + base as u32, |i| 2 + i as u32)
        };
        k.letras.push(p);
        k.acentos.push(acento);
        k.caixa.push(u8::from(maiuscula));
    };
    let mut marcas: Vec<(usize, u32)> = Vec::new();
    let mut n = 0;
    for c in t.nfd() {
        if is_combining_mark(c) {
            marcas.push((n, c as u32));
            continue;
        }
        if c.is_control() && !c.is_whitespace() {
            continue;
        }
        let maiuscula = c.is_uppercase();
        for b in c.to_lowercase() {
            let partes: &[(char, u32)] = match b {
                'æ' => &[('a', 1), ('e', 1)],
                'œ' => &[('o', 1), ('e', 1)],
                'ß' => &[('s', 1), ('s', 1)],
                'ø' => &[('o', 1)],
                'đ' => &[('d', 1)],
                'ł' => &[('l', 1)],
                'ª' => &[('a', 2)],
                'º' => &[('o', 2)],
                _ => &[(b, 0)],
            };
            for (p, a) in partes {
                por(*p, *a, maiuscula);
                n += 1;
            }
        }
    }
    // Acentos: posição a posição; "a" < "á" < "ã" conforme a ordem do CLDR.
    for (i, m) in marcas {
        if i > 0 {
            k.acentos[i - 1] = k.acentos[i - 1] * 64 + 10 + peso_marca(m);
        }
    }
    k
}

fn peso_marca(m: u32) -> u32 {
    // agudo, grave, breve, circunflexo, caron, anel, trema, til, ponto, …, cedilha
    const P: [u32; 11] = [0x301, 0x300, 0x306, 0x302, 0x30c, 0x30a, 0x308, 0x303, 0x307, 0x328, 0x327];
    P.iter().position(|x| *x == m).map_or(20, |i| i as u32)
}

/// Como `localeCompare(…, 'pt')`.
pub fn comparar(a: &str, b: &str) -> Ordering {
    chave(a).cmp(&chave(b))
}

/// Como [`comparar`], mas sem distinguir maiúsculas (`Collator.SECONDARY`).
pub fn comparar_sem_caixa(a: &str, b: &str) -> Ordering {
    let (a, b) = (chave(a), chave(b));
    a.letras.cmp(&b.letras).then_with(|| a.acentos.cmp(&b.acentos))
}

#[cfg(test)]
mod testes {
    use super::*;

    #[test]
    fn nomes() {
        assert_eq!(slug("  Élévation (Têst) -- 2 "), "elevation-test-2");
        assert_eq!(slug(&"a".repeat(49)).len(), 49);
        assert_eq!(resumo_hash(""), "45h");
        assert_eq!(sem_acentos("ELEVAÇÃO à Barra"), "elevacao a barra");
    }

    #[test]
    fn ordem() {
        let mut v = ["Zeta", "Ágil", "alfa", "Alfa", "a b", "ab", "álfa", "Abdominal (crunch)", "Abdominal", "10 kg", "2 kg", "çe", "ca", "cz"];
        v.sort_by(|a, b| comparar(a, b));
        assert_eq!(v, ["10 kg", "2 kg", "a b", "ab", "Abdominal", "Abdominal (crunch)", "Ágil", "alfa", "Alfa", "álfa", "ca", "çe", "cz", "Zeta"]);
        assert_eq!(comparar_sem_caixa("alfa", "ALFA"), Ordering::Equal);
    }
}
