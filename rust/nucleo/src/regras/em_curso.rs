//! Regras do treino em curso e da edição de um treino passado (o mesmo editor).
//! `edicao`: os valores anteriores vêm de treinos anteriores ao início dele e não há sugestões, descanso nem recordes ao vivo.

use super::analise::{Analise, RecordeVivo};
use super::{NovoId, rotinas, supersets, textos};
use crate::datas::{fmt_desc, fmt_dur};
use crate::modelo::{Alvo, Campo, ExTreino, Rotina, Serie, TipoEx, TipoSerie, Treino, bin};
use crate::codec::{Bin, Leitor};
use crate::num::{arredondar, arredondar_int, arredondar2, fmt_kg, js, ler, nz, primeiro_num, topo_alvo};

/// Objetivo de um exercício ao começar (da rotina, de "Repetir" ou de nada).
#[derive(Clone, Default)]
pub struct AlvoEx {
    pub ex_id: String,
    pub series: Option<i32>,
    pub reps: Option<String>,
    pub kg: Option<f64>,
    pub descanso: Option<i32>,
    pub ss: Option<String>,
}
bin!(AlvoEx { ex_id, series, reps, kg, descanso, ss });

#[derive(Default)]
pub struct Marcar {
    pub treino: Treino,
    pub feita: bool,
    pub erro: Option<String>,
    pub recorde: Option<RecordeVivo>,
    pub descanso: Option<i32>,
    pub ir_para: Option<i32>,
}

pub struct LinhaSerie {
    pub rotulo: String,
    pub descricao: String,
    pub anterior: Option<Serie>,
    pub texto_anterior: String,
    /// Um por coluna do tipo.
    pub placeholders: Vec<Option<f64>>,
    pub recorde: bool,
    pub extra: String,
}
pub struct Terminar {
    pub treino: Treino,
    pub recordes: Vec<(i32, i32)>,
    pub nomes: Vec<String>,
    pub duracao: String,
    pub volume: f64,
    pub series: i32,
    pub check_preench: Option<String>,
    pub aviso: Option<String>,
    /// Oferecer atualizar a rotina de origem (posição na lista dada).
    pub rotina: Option<i32>,
}

fn nao_vazio(t: &Option<String>) -> Option<String> {
    t.clone().filter(|s| !s.is_empty())
}

/// Série equivalente do último treino: aquecimentos com aquecimentos, as restantes pela ordem. Séries de trabalho a mais
/// repetem a última de trabalho.
pub fn serie_anterior<'a>(prev: Option<&'a ExTreino>, e: &ExTreino, j: usize) -> Option<&'a Serie> {
    let prev = prev?;
    let aquec = e.series.get(j).is_some_and(Serie::aquec);
    let ord = e.series.iter().take(j).filter(|s| s.aquec() == aquec).count();
    let mut l = prev.series.iter().filter(|s| s.aquec() == aquec);
    let ultima = if aquec { None } else { l.clone().next_back() };
    l.nth(ord).or(ultima)
}

fn placeholder(e: &ExTreino, j: usize, c: Campo, prev: Option<&ExTreino>) -> Option<f64> {
    if let Some(sug) = nz(e.sug_kg).filter(|_| !e.series.get(j).is_some_and(Serie::aquec)) {
        match (c, &e.alvo) {
            (Campo::Kg, _) => return Some(sug),
            (Campo::Reps, Some(a)) => return primeiro_num(&a.reps),
            _ => {}
        }
    }
    serie_anterior(prev, e, j).and_then(|s| s.valor(c)).or_else(|| {
        let a = e.alvo.as_ref()?;
        match c {
            Campo::Kg => a.kg,
            Campo::Reps | Campo::Seg => primeiro_num(&a.reps),
            _ => None,
        }
    })
}

fn preencher(e: &ExTreino, j: usize, cols: &[Campo], prev: Option<&ExTreino>) -> Serie {
    let mut s = e.series[j].clone();
    for c in cols {
        if s.valor(*c).is_none() {
            s.por(*c, placeholder(e, j, *c, prev));
        }
    }
    s
}

/// Séries de aquecimento para uma carga de trabalho: 50% × 8, 70% × 5 e 85% × 3, arredondadas ao passo.
pub fn series_aquecimento(base: f64) -> Vec<Serie> {
    let passo = if base >= 40.0 { 2.5 } else { 1.0 };
    [(0.5, 8.0), (0.7, 5.0), (0.85, 3.0)]
        .into_iter()
        .map(|(f, r)| Serie {
            kg: Some((arredondar(base * f / passo) * passo).max(passo)),
            reps: Some(r),
            ..Serie::por_fazer(TipoSerie::A)
        })
        .collect()
}

pub fn texto_aquecimento(series: &[Serie]) -> String {
    let l: Vec<String> = series
        .iter()
        .map(|s| format!("{} kg × {}", s.kg.map_or(String::new(), fmt_kg), s.reps.map_or(String::new(), js)))
        .collect();
    format!("Aquecimento sugerido: {}", l.join(" · "))
}

/// Ao entrar na edição de um treino passado, as séries antigas sem `feito` ficam feitas.
pub fn preparar_edicao(mut t: Treino) -> Treino {
    for s in t.exercicios.iter_mut().flat_map(|e| &mut e.series) {
        s.feito.get_or_insert(true);
    }
    t
}

/// Campo "Duração (min)"; texto inválido → sem mudança.
pub fn mudar_duracao(mut t: Treino, texto: &str) -> Treino {
    if let Some(m) = ler(texto) {
        t.fim = Some(t.inicio + arredondar_int(m * 60_000.0));
    }
    t
}

/// (feitas, preenchidas por marcar, há séries por fazer)
pub fn contagem(t: &Treino) -> (i32, i32, bool) {
    let (mut f, mut p, mut nao) = (0, 0, false);
    for s in t.exercicios.iter().flat_map(|e| &e.series) {
        if s.marcada() { f += 1 } else { nao = true }
        p += i32::from(s.preenchida());
    }
    (f, p, nao)
}

/// Só as séries marcadas e os exercícios que ficam com alguma.
fn so_feitas(exs: &mut Vec<ExTreino>) {
    for e in exs.iter_mut() {
        e.series.retain(Serie::marcada);
    }
    exs.retain(|e| !e.series.is_empty());
}

impl Analise {
    /// Exercício novo no treino: nº de séries do objetivo, senão da última vez, senão 3; os aquecimentos da última vez mantêm-se.
    pub fn novo_ex_treino(&self, ex_id: &str, alvo: Option<&AlvoEx>) -> ExTreino {
        let prev = self.ultimo_ex(ex_id, i64::MAX, None);
        let n = alvo.and_then(|a| a.series).filter(|n| *n != 0).or(prev.map(|p| p.series.len() as i32).filter(|n| *n != 0)).unwrap_or(3);
        let aquec = |j: usize| prev.and_then(|p| p.series.get(j)).is_some_and(Serie::aquec);
        ExTreino {
            ex_id: ex_id.into(),
            ss: alvo.and_then(|a| nao_vazio(&a.ss)),
            descanso: Some(alvo.and_then(|a| a.descanso).or(prev.and_then(|p| p.descanso)).unwrap_or(self.def.descanso)),
            alvo: alvo.map(|a| Alvo { reps: a.reps.clone().unwrap_or_default(), kg: a.kg }),
            series: (0..n.max(0) as usize).map(|j| Serie::por_fazer(if aquec(j) { TipoSerie::A } else { TipoSerie::N })).collect(),
            ..Default::default()
        }
    }

    pub fn comecar(&self, nome: Option<String>, rotina_id: Option<String>, exs: &[AlvoEx], agora: i64, id: String) -> Treino {
        Treino {
            id,
            nome: nao_vazio(&nome).unwrap_or_else(|| "Treino".into()),
            rotina_id: nao_vazio(&rotina_id),
            inicio: agora,
            exercicios: exs.iter().map(|a| self.novo_ex_treino(&a.ex_id, Some(a))).collect(),
            ..Default::default()
        }
    }

    /// Onde está o exercício `i` no último treino.
    pub fn anterior_do_ex(&self, t: &Treino, i: usize, edicao: bool) -> Option<(u32, u32)> {
        self.ultimo(&t.exercicios[i].ex_id, if edicao { t.inicio } else { i64::MAX }, Some(&t.id))
    }

    fn prev(&self, t: &Treino, i: usize, edicao: bool) -> Option<&ExTreino> {
        self.anterior_do_ex(t, i, edicao).map(|(a, b)| self.ocorrencia(a, b))
    }

    fn colunas(&self, ex_id: &str) -> &'static [Campo] {
        self.ex(ex_id).tipo.colunas()
    }

    pub fn anterior(&self, t: &Treino, i: usize, j: usize, edicao: bool) -> Option<Serie> {
        serie_anterior(self.prev(t, i, edicao), &t.exercicios[i], j).cloned()
    }

    pub fn placeholder(&self, t: &Treino, i: usize, j: usize, c: Campo, edicao: bool) -> Option<f64> {
        placeholder(&t.exercicios[i], j, c, self.prev(t, i, edicao))
    }

    pub fn linhas(&self, t: &Treino, i: usize, recorde: Option<i32>, edicao: bool) -> Vec<LinhaSerie> {
        let e = &t.exercicios[i];
        let tipo = self.ex(&e.ex_id).tipo;
        let prev = self.prev(t, i, edicao);
        let rotulos = textos::rotulos(&e.series);
        e.series
            .iter()
            .zip(rotulos)
            .enumerate()
            .map(|(j, (s, rotulo))| {
                let p = serie_anterior(prev, e, j);
                LinhaSerie {
                    rotulo,
                    descricao: format!("Série {}, {}", j + 1, textos::nome_serie(s.tipo)),
                    anterior: p.cloned(),
                    texto_anterior: textos::anterior(tipo, p),
                    placeholders: tipo.colunas().iter().map(|c| placeholder(e, j, *c, prev)).collect(),
                    recorde: recorde == Some(j as i32),
                    extra: textos::extra(s),
                }
            })
            .collect()
    }

    /// Tocou em "Anterior": copia os valores sugeridos de todas as colunas para a série.
    pub fn usar_anterior(&self, mut t: Treino, i: usize, j: usize, edicao: bool) -> Treino {
        let Some(e) = t.exercicios.get(i).filter(|e| j < e.series.len()) else { return t };
        let prev = self.prev(&t, i, edicao);
        let novos: Vec<_> = self.colunas(&e.ex_id).iter().map(|c| (*c, placeholder(e, j, *c, prev))).collect();
        for (c, v) in novos {
            if v.is_some() {
                t.exercicios[i].series[j].por(c, v);
            }
        }
        t
    }

    /// Série normal por fazer com os valores da última.
    pub fn nova_serie(&self, mut t: Treino, i: usize) -> Treino {
        if let Some(e) = t.exercicios.get_mut(i) {
            let mut nova = Serie::por_fazer(TipoSerie::N);
            if let Some(u) = e.series.last() {
                for c in self.colunas(&e.ex_id) {
                    nova.por(*c, u.valor(*c));
                }
            }
            e.series.push(nova);
        }
        t
    }

    /// Toque no ✓: marca (preenchendo os campos vazios com os valores sugeridos) ou desmarca.
    pub fn alternar_feito(&self, mut t: Treino, i: usize, j: usize, edicao: bool) -> Marcar {
        match t.exercicios.get_mut(i).and_then(|e| e.series.get_mut(j)) {
            Some(s) if s.marcada() => {
                s.feito = Some(false);
                Marcar { treino: t, ..Default::default() }
            }
            _ => self.marcar(t, i, j, edicao),
        }
    }

    pub fn marcar(&self, mut t: Treino, i: usize, j: usize, edicao: bool) -> Marcar {
        let Some(s) = t.exercicios.get(i).and_then(|e| e.series.get(j)) else {
            return Marcar { treino: t, ..Default::default() };
        };
        if s.marcada() {
            return Marcar { treino: t, feita: true, ..Default::default() };
        }
        let tipo = self.ex(&t.exercicios[i].ex_id).tipo;
        let mut s = preencher(&t.exercicios[i], j, tipo.colunas(), self.prev(&t, i, edicao));
        let faltam: Vec<&str> =
            tipo.colunas().iter().filter(|c| s.valor(**c).is_none() && !tipo.opcional(**c)).map(|c| tipo.cabecalho(*c)).collect();
        s.feito = if faltam.is_empty() { Some(true) } else { s.feito };
        t.exercicios[i].series[j] = s;
        if !faltam.is_empty() {
            let erro = Some(format!("Preenche {} antes de marcar", faltam.join(" e ")));
            return Marcar { treino: t, erro, ..Default::default() };
        }
        if edicao {
            return Marcar { treino: t, feita: true, ..Default::default() };
        }
        let recorde = self.recorde_ao_vivo(&t, i, j);
        let l = &t.exercicios;
        let (descanso, ir_para) = if supersets::ligado(l, i) {
            (None, Some(i as i32 + 1))
        } else {
            // fim de uma volta do superset: voltar ao primeiro exercício dele, se ainda tiver séries por fazer
            let mut g = i;
            while g > 0 && supersets::ligado(l, g - 1) {
                g -= 1;
            }
            (l[i].descanso.filter(|d| *d > 0), (g < i && l[g].series.iter().any(|s| !s.marcada())).then_some(g as i32))
        };
        Marcar { treino: t, feita: true, erro: None, recorde, descanso, ir_para }
    }

    /// Sobrecarga progressiva: nas 2 últimas sessões todas as séries chegaram ao topo do objetivo com a mesma carga.
    pub fn sugestao(&self, t: &Treino, i: usize, edicao: bool) -> Option<(String, Option<f64>)> {
        let e = t.exercicios.get(i)?;
        let alvo = e.alvo.as_ref().filter(|_| !edicao && self.def.sugestoes)?;
        let x = self.ex(&e.ex_id);
        let topo = nz(topo_alvo(&alvo.reps))?;
        let campo = match x.tipo {
            TipoEx::Dist => return None,
            TipoEx::Tempo => Campo::Seg,
            _ => Campo::Reps,
        };
        let sess = self.sessoes_recentes(&e.ex_id, Some(&t.id), 2);
        if sess.len() < 2 || sess.iter().flatten().any(|s| s.valor(campo).unwrap_or(0.0) < topo) {
            return None;
        }
        let kg = |ss: &[&Serie]| ss.iter().map(|s| s.kg.unwrap_or(0.0)).fold(f64::NEG_INFINITY, f64::max);
        let carga = kg(&sess[0]);
        if carga != kg(&sess[1]) {
            return None;
        }
        let un = format!("{} {}", js(topo), if campo == Campo::Seg { "s" } else { "repetições" });
        if x.tipo == TipoEx::Kg || (x.tipo == TipoEx::Pc && carga > 0.0) {
            let novo = arredondar2(carga + self.def.inc_kg);
            let txt = format!("Fizeste {un} em todas as séries nas últimas 2 vezes com {} kg. Sobe para {} kg.", fmt_kg(carga), fmt_kg(novo));
            return Some((txt, Some(novo)));
        }
        if campo == Campo::Seg {
            return Some((format!("Aguentaste {un} em todas as séries nas últimas 2 vezes. Tenta {} s.", js(topo + 5.0)), None));
        }
        let peso = x.tipo == TipoEx::Reps && self.catalogo.visivel(&format!("{}-peso", e.ex_id));
        let peso = if peso { ", ou passa para a versão com peso" } else { "" };
        Some((format!("Fizeste {un} em todas as séries nas últimas 2 vezes. Tenta {} por série{peso}.", js(topo + 1.0)), None))
    }

    pub fn dica_sugestao(&self, t: &Treino, i: usize, edicao: bool) -> Option<(String, Option<f64>)> {
        let e = t.exercicios.get(i).filter(|e| e.sem_sug != Some(true))?;
        let sg = self.sugestao(t, i, edicao)?;
        Some(nz(e.sug_kg).map_or(sg, |kg| (format!("Sugestão aplicada: {} kg.", fmt_kg(kg)), None)))
    }

    /// Só em exercícios de kg, a partir de 20 kg de carga de trabalho.
    pub fn aquecimento(&self, t: &Treino, i: usize, edicao: bool) -> Option<Vec<Serie>> {
        let e = t.exercicios.get(i).filter(|e| self.ex(&e.ex_id).tipo == TipoEx::Kg)?;
        let j = e.series.iter().position(|s| !s.aquec())?;
        let base = e.series[j].kg.or_else(|| self.placeholder(t, i, j, Campo::Kg, edicao))?;
        (base >= 20.0).then(|| series_aquecimento(base))
    }

    pub fn dica_aquecimento(&self, t: &Treino, i: usize, edicao: bool) -> Option<(String, Vec<Serie>)> {
        let e = t.exercicios.get(i)?;
        if e.sem_aq == Some(true) || edicao || e.series.iter().any(|s| s.aquec() || s.marcada()) {
            return None;
        }
        self.aquecimento(t, i, edicao).map(|aq| (texto_aquecimento(&aq), aq))
    }

    pub fn adicionar_aquecimento(&self, mut t: Treino, i: usize, edicao: bool) -> Treino {
        if let Some(mut aq) = self.aquecimento(&t, i, edicao) {
            aq.append(&mut t.exercicios[i].series);
            t.exercicios[i].series = aq;
        }
        t
    }

    pub fn adicionar_exercicios(&self, mut t: Treino, ids: &[String]) -> Treino {
        t.exercicios.extend(ids.iter().map(|id| self.novo_ex_treino(id, None)));
        t
    }

    /// Mesmos tipos de série e superset, sem valores nem notas.
    pub fn trocar_exercicio(&self, mut t: Treino, i: usize, novo_id: &str, novo: NovoId) -> Treino {
        if let Some(e) = t.exercicios.get(i) {
            let series = e.series.iter().map(|s| Serie::por_fazer(s.tipo)).collect();
            t.exercicios[i] = ExTreino { series, ss: e.ss.clone(), ..self.novo_ex_treino(novo_id, None) };
            supersets::normalizar(&mut t.exercicios, novo);
        }
        t
    }

    pub fn proxima_serie(&self, t: &Treino) -> String {
        for e in &t.exercicios {
            if let Some(j) = e.series.iter().position(|s| !s.marcada()) {
                let nome = &self.ex(&e.ex_id).nome;
                if e.series[j].aquec() {
                    return format!("{nome}, aquecimento");
                }
                return format!("{nome}, série {}", e.series[..=j].iter().filter(|s| !s.aquec()).count());
            }
        }
        String::new()
    }

    /// Treino a guardar. `marcar`: as séries preenchidas contam como feitas; `vazio`: fica sem exercícios.
    pub fn construir(&self, mut t: Treino, marcar: bool, vazio: bool, agora: i64, novo: NovoId) -> Treino {
        if marcar && !vazio {
            for i in 0..t.exercicios.len() {
                let prev = self.prev(&t, i, false);
                let e = &t.exercicios[i];
                let cols = self.colunas(&e.ex_id);
                let series = (0..e.series.len())
                    .map(|j| {
                        if e.series[j].preenchida() {
                            Serie { feito: Some(true), ..preencher(e, j, cols, prev) }
                        } else {
                            e.series[j].clone()
                        }
                    })
                    .collect();
                t.exercicios[i].series = series;
            }
        }
        if vazio {
            t.exercicios.clear();
        } else {
            so_feitas(&mut t.exercicios);
        }
        supersets::normalizar(&mut t.exercicios, novo);
        t.fim = Some(agora);
        t
    }

    pub fn preparar_terminar(&self, t: Treino, marcar: bool, vazio: bool, agora: i64, rotinas: &[Rotina], novo: NovoId) -> Terminar {
        let (feitas, preench, nao_feitas) = contagem(&t);
        let rotina_id = t.rotina_id.clone();
        let f = self.construir(t, marcar, vazio, agora, novo);
        let recordes = self.recordes(&f);
        let (volume, series) = self.estat(&f, false);
        let rotina = rotina_id
            .and_then(|id| rotinas.iter().position(|r| r.id == id))
            .filter(|k| !vazio && rotinas::estrutura_mudou(&rotinas[*k], &f))
            .map(|k| k as i32);
        let check_preench = (!vazio && feitas > 0 && preench > 0).then(|| match preench {
            1 => "Guardar também a série preenchida que não marcaste".into(),
            n => format!("Guardar também as {n} séries preenchidas que não marcaste"),
        });
        let aviso = if vazio {
            Some("O treino fica no histórico com a duração e as notas, sem séries.")
        } else if check_preench.is_none() && nao_feitas {
            Some("As séries não marcadas não são guardadas.")
        } else {
            None
        };
        Terminar {
            nomes: recordes.iter().map(|(i, _)| self.ex(&f.exercicios[*i as usize].ex_id).nome.clone()).collect(),
            recordes,
            duracao: fmt_dur(f.duracao_ms()),
            volume,
            series,
            check_preench,
            aviso: aviso.map(Into::into),
            rotina,
            treino: f,
        }
    }

    pub fn finalizar(&self, t: Treino, marcar: bool, vazio: bool, notas: &str, agora: i64, novo: NovoId) -> Treino {
        let mut f = self.construir(t, marcar, vazio, agora, novo);
        f.notas = crate::texto::aparar(notas).into();
        f.prs = Some(self.recordes(&f).len() as i32);
        for e in &mut f.exercicios {
            e.alvo = None;
        }
        f
    }

    /// None: não sobra nenhuma série feita.
    pub fn guardar_edicao(&self, mut t: Treino, novo: NovoId) -> Option<Treino> {
        so_feitas(&mut t.exercicios);
        if t.exercicios.is_empty() {
            return None;
        }
        supersets::normalizar(&mut t.exercicios, novo);
        t.prs = Some(self.recordes(&t).len() as i32);
        Some(t)
    }
}

/// Muda de posição; nos extremos não faz nada.
pub fn mover<T: supersets::ComSs>(l: &mut Vec<T>, i: i32, d: i32, novo: NovoId) {
    let k = i + d;
    let n = l.len() as i32;
    if d != 0 && (0..n).contains(&i) && (0..n).contains(&k) {
        let e = l.remove(i as usize);
        l.insert(k as usize, e);
        supersets::normalizar(l, novo);
    }
}

pub fn remover<T: supersets::ComSs>(l: &mut Vec<T>, i: i32, novo: NovoId) {
    if (0..l.len() as i32).contains(&i) {
        l.remove(i as usize);
        supersets::normalizar(l, novo);
    }
}

/// Linha por baixo do nome do exercício: descanso e objetivo.
pub fn meta_exercicio(t: &Treino, i: usize) -> String {
    let e = &t.exercicios[i];
    let mut s = if supersets::ligado(&t.exercicios, i) {
        "Sem descanso: segue para o próximo".to_owned()
    } else {
        format!("Descanso {}", fmt_desc(e.descanso.unwrap_or(0)))
    };
    if let Some(a) = &e.alvo {
        let kg = nz(a.kg);
        if !a.reps.is_empty() || kg.is_some() {
            s += &format!(" · objetivo {}", a.reps);
        }
        if let Some(kg) = kg {
            s += &format!(" a {} kg", fmt_kg(kg));
        }
    }
    s
}
