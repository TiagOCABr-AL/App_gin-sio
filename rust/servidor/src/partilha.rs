//! Treinos partilhados entre contas: o que cada pessoa vê dos treinos das outras (o mesmo que o `server.py`).

use std::collections::{BTreeMap, BTreeSet, HashMap};

use rusqlite::{Connection, params};
use serde_json::{Map, Value, json};

use crate::bd::Res;

/// Vale para quem ainda não escolheu; cada pessoa liga ou desliga a sua em Definições.
pub const PARTILHA_INICIAL: bool = true;
const CAMPOS_SERIE: [&str; 5] = ["kg", "reps", "seg", "km", "min"];

fn texto(v: Option<&Value>, maximo: usize) -> String {
    v.and_then(Value::as_str).map(|s| s.chars().take(maximo).collect()).unwrap_or_default()
}

fn numero(v: Option<&Value>) -> Option<Value> {
    v.filter(|v| v.is_number()).cloned()
}

fn lista(v: Option<&Value>) -> impl Iterator<Item = &Map<String, Value>> {
    v.and_then(Value::as_array).into_iter().flatten().filter_map(Value::as_object)
}

fn serie_publica(s: &Map<String, Value>) -> Value {
    let tipo = s.get("tipo").and_then(Value::as_str).filter(|t| matches!(*t, "N" | "A" | "F" | "D")).unwrap_or("N");
    let mut fora = Map::new();
    fora.insert("tipo".into(), tipo.into());
    for k in CAMPOS_SERIE {
        if let Some(v) = numero(s.get(k)) {
            fora.insert(k.into(), v);
        }
    }
    Value::Object(fora)
}

/// O que os outros veem de um treino. Só passa o que está aqui: notas, RPE, rotina e dados do corpo ficam de fora.
fn treino_publico(doc: &Value, pessoa: i64, criados: &HashMap<String, Value>) -> Value {
    let mut exercicios = Vec::new();
    for e in lista(doc.get("exercicios")) {
        let Some(id) = e.get("exId").and_then(Value::as_str) else { continue };
        let mut x = json!({"exId": id, "ss": e.get("ss").filter(|v| v.is_string())});
        // Exercício criado por essa pessoa: quem vê não o tem na sua biblioteca.
        if let Some(meu) = criados.get(id) {
            for k in ["nome", "grupo", "tipo"] {
                x[k] = texto(meu.get(k), 80).into();
            }
        }
        x["series"] = lista(e.get("series")).filter(|s| s.get("feito") != Some(&Value::Bool(false))).map(serie_publica).collect();
        exercicios.push(x);
    }
    let inicio = doc.get("inicio").cloned().unwrap_or(Value::Null);
    json!({
        "pessoa": pessoa, "id": texto(doc.get("id"), 80), "nome": texto(doc.get("nome"), 200),
        "fim": numero(doc.get("fim")).unwrap_or_else(|| inicio.clone()), "inicio": inicio,
        "prs": numero(doc.get("prs")).unwrap_or_else(|| 0.into()), "exercicios": exercicios,
    })
}

fn treinos_ate(filtro: &str) -> String {
    format!(
        "SELECT * FROM (SELECT t.uid AS uid, t.dados AS dados, \
         CASE WHEN json_valid(t.dados) THEN json_extract(t.dados, '$.inicio') END AS ini \
         FROM treinos t JOIN utilizadores u ON u.id=t.uid WHERE t.apagado=0 AND t.uid<>?1 AND COALESCE(u.partilha, ?2)=1) \
         WHERE typeof(ini) IN ('integer', 'real') AND ini<?3 {filtro}"
    )
}

/// `GET /api/partilhados`: treinos terminados das outras contas que partilham, do mais recente para o mais antigo.
pub fn partilhados(con: &mut Connection, uid: i64, antes: f64, quantos: i64) -> Res<Value> {
    let tx = con.transaction()?;
    let pessoas: BTreeMap<i64, String> = tx
        .prepare_cached("SELECT id, nome, perfil FROM utilizadores WHERE id<>? AND COALESCE(partilha, ?)=1")?
        .query_map(params![uid, PARTILHA_INICIAL], |r| {
            let perfil: Option<Value> = r.get::<_, Option<String>>(2)?.and_then(|p| serde_json::from_str(&p).ok());
            let nome = texto(perfil.as_ref().and_then(|p| p.get("nome")), 60);
            Ok((r.get(0)?, if nome.is_empty() { r.get(1)? } else { nome }))
        })?
        .collect::<Res<_>>()?;
    // A página acaba num instante, não num número certo de treinos: dois que começaram ao mesmo tempo vêm juntos.
    let corte: Option<f64> = tx
        .prepare_cached(&treinos_ate("ORDER BY ini DESC LIMIT 1 OFFSET ?4"))?
        .query_map(params![uid, PARTILHA_INICIAL, antes, quantos - 1], |r| r.get(2))?
        .next()
        .transpose()?;
    let desde = corte.unwrap_or(f64::NEG_INFINITY);
    let linhas: Vec<(i64, String)> = tx
        .prepare_cached(&treinos_ate("AND ini>=?4 ORDER BY ini DESC, uid"))?
        .query_map(params![uid, PARTILHA_INICIAL, antes, desde], |r| Ok((r.get(0)?, r.get(1)?)))?
        .collect::<Res<_>>()?;
    let mais = corte.is_some() && tx.prepare_cached(&treinos_ate("LIMIT 1"))?.exists(params![uid, PARTILHA_INICIAL, desde])?;
    let mut criados: HashMap<i64, HashMap<String, Value>> = HashMap::new();
    for p in linhas.iter().map(|l| l.0).collect::<BTreeSet<_>>() {
        let mut st = tx.prepare_cached("SELECT id, dados FROM exercicios WHERE uid=? AND apagado=0")?;
        let l = st.query_map([p], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?)))?;
        criados.insert(p, l.filter_map(|x| x.ok().and_then(|(id, d)| Some((id, serde_json::from_str(&d).ok()?)))).collect());
    }
    let treinos: Vec<Value> = linhas
        .iter()
        .filter_map(|(p, d)| Some(treino_publico(&serde_json::from_str(d).ok()?, *p, &criados[p])))
        .collect();
    let pessoas: Vec<Value> = pessoas.into_iter().map(|(id, nome)| json!({"id": id, "nome": nome})).collect();
    Ok(json!({"pessoas": pessoas, "treinos": treinos, "mais": mais}))
}

pub fn mudar(con: &Connection, uid: i64, ligada: bool) -> Res<()> {
    con.execute("UPDATE utilizadores SET partilha=? WHERE id=?", params![ligada, uid]).map(|_| ())
}
