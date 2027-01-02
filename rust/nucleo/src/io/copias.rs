//! Cópias de segurança em JSON, compatíveis com o servidor: lê `treinos-v1` e `treinos-v2`, escreve `treinos-v1`.

use jiff::tz::TimeZone;
use serde::Serialize;
use serde_json::{Value, ser::PrettyFormatter};

use crate::datas::iso_minutos;
use crate::modelo::{DeJson, Definicoes, Exercicio, Medida, Notas, Obj, Pacote, ParaJson, Rotina, Treino, para_json, texto_json};

pub const INVALIDA: &str = "Ficheiro de cópia inválido";

pub struct Conta {
    pub nome: Option<String>,
    /// JSON do perfil (só nas v2).
    pub perfil: Option<String>,
    pub pacote: Pacote,
    pub ignorados: i32,
}
pub struct Copia {
    pub v2: bool,
    pub exportado: Option<String>,
    pub contas: Vec<Conta>,
}

/// Ids aceites pelo servidor.
pub fn id_valido(id: &str) -> bool {
    (1..=64).contains(&id.len()) && id.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'_' || c == b'-')
}

fn texto(v: Option<&Value>) -> Option<String> {
    v.filter(|v| !v.is_null()).and_then(String::de_json)
}

fn doc_valido(d: &Value) -> Option<(&Obj, String)> {
    let o = d.as_object()?;
    texto(o.get("id")).filter(|id| id_valido(id)).map(|id| (o, id))
}

pub fn ler(t: &str) -> Result<Copia, &'static str> {
    let raiz: Value = serde_json::from_str(t.strip_prefix('\u{feff}').unwrap_or(t)).map_err(|_| INVALIDA)?;
    let o = raiz.as_object().ok_or(INVALIDA)?;
    let exportado = texto(o.get("exportado"));
    match texto(o.get("formato")).as_deref() {
        Some("treinos-v1") => Ok(Copia { v2: false, exportado, contas: vec![ler_conta(o, texto(o.get("conta")), None)] }),
        Some("treinos-v2") => {
            let contas = o.get("contas").and_then(Value::as_array).into_iter().flatten().filter_map(Value::as_object);
            let perfil = |c: &Obj| c.get("perfil").filter(|p| p.is_object()).map(Value::to_string);
            Ok(Copia { v2: true, exportado, contas: contas.map(|c| ler_conta(c, texto(c.get("nome")), perfil(c))).collect() })
        }
        _ => Err(INVALIDA),
    }
}

/// Documentos sem id válido ou ilegíveis são saltados e contados.
fn ler_conta(o: &Obj, nome: Option<String>, perfil: Option<String>) -> Conta {
    let mut ignorados = 0;
    fn docs<T: DeJson>(o: &Obj, col: &str, ignorados: &mut i32) -> Vec<T> {
        let l = o.get(col).and_then(Value::as_array).map_or(&[][..], Vec::as_slice);
        let v: Vec<T> = l.iter().filter_map(|d| doc_valido(d).and_then(|_| T::de_json(d))).collect();
        *ignorados += (l.len() - v.len()) as i32;
        v
    }
    let mut p = Pacote {
        rotinas: docs(o, "rotinas", &mut ignorados),
        treinos: docs(o, "treinos", &mut ignorados),
        exercicios: docs(o, "exercicios", &mut ignorados),
        medidas: docs(o, "medidas", &mut ignorados),
        ..Default::default()
    };
    for d in o.get("definicoes").and_then(Value::as_array).into_iter().flatten() {
        let lido = match doc_valido(d) {
            Some((_, id)) if id == "geral" => Definicoes::de_json(d).map(|x| p.def = Some(x)),
            Some((doc, id)) if id == "notas-ex" => doc.get("notas").and_then(Value::as_object).map(|m| p.notas_ex = notas(m)),
            _ => None, // outros documentos de definições não têm onde ficar
        };
        ignorados += i32::from(lido.is_none());
    }
    Conta { nome, perfil, pacote: p, ignorados }
}

pub fn notas(m: &Obj) -> Notas {
    m.iter().filter_map(|(k, v)| v.as_str().map(|v| (k.clone(), v.to_owned()))).collect()
}

pub struct ParaCopiar<'a> {
    pub rotinas: &'a Vec<Rotina>,
    pub treinos: &'a Vec<Treino>,
    pub exercicios: &'a Vec<Exercicio>,
    pub medidas: &'a Vec<Medida>,
    pub def: &'a Definicoes,
    pub notas_ex: &'a Notas,
    pub ativo: &'a Option<Treino>,
}

/// JSON com indentação de 1 espaço, como `GET /api/exportar`.
pub fn escrever(e: &ParaCopiar, conta: &Option<String>, agora: i64, z: &TimeZone) -> String {
    let mut s = String::with_capacity(1024 + e.treinos.len() * 2048);
    s += "{\"rotinas\":";
    e.rotinas.json(&mut s);
    s += ",\"treinos\":";
    e.treinos.json(&mut s);
    s += ",\"exercicios\":";
    e.exercicios.json(&mut s);
    s += ",\"medidas\":";
    e.medidas.json(&mut s);
    s += ",\"definicoes\":[{\"id\":\"geral\",";
    s += &para_json(e.def)[1..];
    s += ",{\"id\":\"notas-ex\",\"notas\":";
    notas_json(e.notas_ex, &mut s);
    s += "}],\"ativo\":";
    e.ativo.json(&mut s);
    s += ",\"agora\":";
    s += format!("{}.{:03}", agora.div_euclid(1000), agora.rem_euclid(1000)).trim_end_matches('0').trim_end_matches('.');
    s += ",\"formato\":\"treinos-v1\",\"conta\":";
    conta.json(&mut s);
    s += ",\"exportado\":";
    texto_json(&iso_minutos(agora, z), &mut s);
    s.push('}');

    let v: Value = serde_json::from_str(&s).expect("JSON acabado de escrever");
    let mut out = Vec::with_capacity(s.len() * 2);
    v.serialize(&mut serde_json::Serializer::with_formatter(&mut out, PrettyFormatter::with_indent(b" "))).expect("escrita em memória");
    String::from_utf8(out).expect("UTF-8")
}

pub fn notas_json(n: &Notas, s: &mut String) {
    s.push('{');
    for (i, (k, v)) in n.iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        texto_json(k, s);
        s.push(':');
        texto_json(v, s);
    }
    s.push('}');
}
