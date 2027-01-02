//! Operações que o Kotlin pode chamar. A posição na lista é o número da operação: a ordem tem de ser a do enum `Op`
//! do Kotlin (o teste `NativoTest` compara os nomes).

use std::collections::HashMap;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, LazyLock, Mutex, RwLock};

use bigorna_nucleo::biblioteca::{BIBLIOTECA, Catalogo, ROTINAS_EXEMPLO};
use bigorna_nucleo::codec::{Bin, EscTexto, Leitor};
use bigorna_nucleo::datas::{self, zona};
use bigorna_nucleo::estatisticas::{self as est, Metrica, Progresso, ProgressoExercicio};
use bigorna_nucleo::io::{copias, csv, hevy};
use bigorna_nucleo::modelo::{
    Campo, Definicoes, ExRotina, ExTreino, Exercicio, Medida, Notas, Rotina, Serie, TipoSerie, Treino,
};
use bigorna_nucleo::num;
use bigorna_nucleo::regras::analise::{Analise, RecordeVivo};
use bigorna_nucleo::regras::em_curso::{self, AlvoEx, Marcar};
use bigorna_nucleo::regras::supersets::{self, ComSs};
use bigorna_nucleo::regras::{rotinas, textos};
use bigorna_nucleo::sinc::armazem::Armazem;
use bigorna_nucleo::sinc::documentos::{Chave, Colecao, Valor};
use bigorna_nucleo::sinc::motor::trinco;
use bigorna_nucleo::sinc::{self, Efeitos, Motor, Mudanca, Passo};
use bigorna_nucleo::texto;

type Saida<'a> = &'a mut Vec<u8>;

// ---------- objetos que ficam do lado do Rust ----------

#[derive(Clone)]
enum Objeto {
    Catalogo(Arc<Catalogo>),
    Analise(Arc<Analise>),
    Progresso(Arc<Progresso>),
    Exercicio(Arc<ProgressoExercicio>),
    Armazem(Arc<Mutex<Armazem>>),
    Motor(Arc<Mutex<Motor>>),
}

static OBJETOS: LazyLock<RwLock<HashMap<i64, Objeto>>> = LazyLock::new(RwLock::default);

fn guardar(o: Objeto) -> i64 {
    static PROXIMO: AtomicI64 = AtomicI64::new(1);
    let id = PROXIMO.fetch_add(1, Ordering::Relaxed);
    OBJETOS.write().unwrap_or_else(|e| e.into_inner()).insert(id, o);
    id
}

macro_rules! objeto {
    ($f:ident, $v:ident, $t:ty) => {
        fn $f(r: &mut Leitor) -> Arc<$t> {
            let id: i64 = r.ler();
            match OBJETOS.read().unwrap_or_else(|e| e.into_inner()).get(&id) {
                Some(Objeto::$v(o)) => o.clone(),
                _ => panic!(concat!(stringify!($v), " {} já foi libertado"), id),
            }
        }
    };
}
objeto!(catalogo, Catalogo, Catalogo);
objeto!(analise, Analise, Analise);
objeto!(progresso, Progresso, Progresso);
objeto!(exercicio, Exercicio, ProgressoExercicio);
objeto!(armazem, Armazem, Mutex<Armazem>);
objeto!(motor, Motor, Mutex<Motor>);

// ---------- resultados ----------

/// Corre `f` com um gerador de identificadores: o resultado leva `\u{1}k` no lugar do k-ésimo identificador e o Kotlin
/// troca-o pelo que o gerador dele der. O nº de identificadores vai à frente.
fn com_ids(w: Saida, f: impl FnOnce(&mut dyn FnMut() -> String, Saida)) {
    let ini = w.len();
    0i32.esc(w);
    let mut n = 0i32;
    f(
        &mut || {
            n += 1;
            format!("\u{1}{}", n - 1)
        },
        w,
    );
    w[ini..ini + 4].copy_from_slice(&n.to_le_bytes());
}

/// Treino a partir de outro: os exercícios que não mudaram vão só com a posição que tinham (o Kotlin reaproveita-os).
fn esc_treino(base: &Treino, t: &Treino, w: Saida) {
    Treino { exercicios: Vec::new(), ..t.clone() }.esc(w);
    t.exercicios.len().esc(w);
    for (k, e) in t.exercicios.iter().enumerate() {
        let igual = if base.exercicios.get(k) == Some(e) { Some(k) } else { base.exercicios.iter().position(|b| b == e) };
        igual.map_or(-1, |k| k as i32).esc(w);
        if igual.is_none() {
            e.esc(w);
        }
    }
}

/// Lê um treino, aplica `f` e escreve o resultado.
fn mudar(r: &mut Leitor, w: Saida, f: impl FnOnce(Treino, &mut Leitor) -> Treino) {
    let base: Treino = r.ler();
    let t = f(base.clone(), r);
    esc_treino(&base, &t, w);
}

fn esc_recorde(x: &Option<RecordeVivo>, w: Saida) {
    w.push(u8::from(x.is_some()));
    if let Some(x) = x {
        x.nome.esc(w);
        x.serie.esc(w);
        x.rm.esc(w);
        x.antes.esc(w);
        x.tipo.esc(w);
    }
}

fn esc_marcar(base: &Treino, m: &Marcar, w: Saida) {
    esc_treino(base, &m.treino, w);
    m.feita.esc(w);
    m.erro.esc(w);
    esc_recorde(&m.recorde, w);
    m.descanso.esc(w);
    m.ir_para.esc(w);
}

/// Posição original e superset de um exercício: chega para mover e remover em treinos e rotinas.
struct Posicao(i32, Option<String>);
impl ComSs for Posicao {
    fn ss(&self) -> Option<&str> {
        self.1.ss()
    }
    fn por_ss(&mut self, ss: Option<String>) {
        self.1 = ss;
    }
}
fn posicoes(r: &mut Leitor) -> Vec<Posicao> {
    r.ler::<Vec<Option<String>>>().into_iter().zip(0..).map(|(s, i)| Posicao(i, s)).collect()
}
fn esc_posicoes(l: Vec<Posicao>, w: Saida) {
    l.into_iter().map(|p| (p.0, p.1)).collect::<Vec<_>>().esc(w);
}

fn esc_pares<'a>(l: impl Iterator<Item = (&'a str, &'a str)>, w: Saida) {
    l.map(|(a, b)| (a.to_owned(), b.to_owned())).collect::<Vec<_>>().esc(w);
}

fn ler_valor(c: Colecao, r: &mut Leitor) -> Valor {
    match c {
        Colecao::Rotinas => Valor::Rotina(r.ler()),
        Colecao::Treinos | Colecao::Estado => Valor::Treino(r.ler()),
        Colecao::Exercicios => Valor::Exercicio(r.ler()),
        Colecao::Medidas => Valor::Medida(r.ler()),
        Colecao::Definicoes => Valor::Definicoes(r.ler()),
    }
}

/// Endereço do documento em memória, para reconhecer os que vieram do Kotlin nesta chamada.
fn endereco(v: &Option<Valor>) -> *const () {
    match v {
        Some(Valor::Rotina(x)) => Arc::as_ptr(x).cast(),
        Some(Valor::Treino(x)) => Arc::as_ptr(x).cast(),
        Some(Valor::Exercicio(x)) => Arc::as_ptr(x).cast(),
        Some(Valor::Medida(x)) => Arc::as_ptr(x).cast(),
        Some(Valor::Definicoes(x)) => Arc::as_ptr(x).cast(),
        Some(Valor::Notas(_)) | None => std::ptr::null(),
    }
}

/// Um documento que o Kotlin acabou de escrever vai só com a posição que tinha no pedido.
fn esc_doc<T: Bin>(x: &Arc<T>, escritos: &[*const ()], w: Saida) {
    match escritos.iter().position(|e| *e == Arc::as_ptr(x).cast()) {
        Some(k) => (k as i32).esc(w),
        None => {
            (-1i32).esc(w);
            x.esc(w);
        }
    }
}

fn esc_mudanca<T: Bin>(m: &Mudanca<T>, escritos: &[*const ()], w: Saida) {
    match m {
        Mudanca::Nada => w.push(0),
        Mudanca::Lista(l) => {
            w.push(1);
            l.len().esc(w);
            l.iter().for_each(|x| esc_doc(x, escritos, w));
        }
        Mudanca::Passos(l) => {
            w.push(2);
            l.len().esc(w);
            for p in l {
                match p {
                    Passo::Tirar(i) => (*i, -2i32).esc(w),
                    Passo::Por(i, x) => {
                        i.esc(w);
                        esc_doc(x, escritos, w);
                    }
                }
            }
        }
    }
}

fn esc_efeitos(e: &Efeitos, escritos: &[*const ()], w: Saida) {
    esc_mudanca(&e.rotinas, escritos, w);
    esc_mudanca(&e.treinos, escritos, w);
    esc_mudanca(&e.exercicios, escritos, w);
    esc_mudanca(&e.medidas, escritos, w);
    e.definicoes.esc(w);
    e.notas.esc(w);
    match &e.ativo {
        None => w.push(0),
        Some(None) => w.push(1),
        Some(Some(t)) => {
            w.push(2);
            esc_doc(t, escritos, w);
        }
    }
    e.recusadas.esc(w);
    e.sincronizar.esc(w);
    e.gravar.esc(w);
}

// ---------- lista ----------

macro_rules! operacoes {
    ($($nome:ident ($r:ident, $w:ident) $corpo:block)*) => {
        const NOMES: &[&str] = &[$(stringify!($nome)),*];
        #[allow(non_camel_case_types, clippy::upper_case_acronyms)]
        #[repr(i32)]
        enum Op { $($nome),* }
        pub fn executar(op: i32, args: &[u8], saida: Saida) {
            let mut leitor = Leitor::novo(args);
            $(if op == Op::$nome as i32 {
                let ($r, $w) = (&mut leitor, saida);
                return $corpo;
            })*
            panic!("operação desconhecida");
        }
    };
}

operacoes! {
    NOMES(_r, w) { NOMES.iter().map(|n| (*n).to_owned()).collect::<Vec<_>>().esc(w) }
    LIBERTAR(r, _w) {
        let id: i64 = r.ler();
        let o = OBJETOS.write().unwrap_or_else(|e| e.into_inner()).remove(&id);
        drop(o); // depois de largar o trinco
    }

    // números e datas
    NUM_LER(r, w) { num::ler(r.texto()).esc(w) }
    NUM_FMT(r, w) { num::fmt_n(r.ler(), r.ler()).esc(w) }
    NUM_KG(r, w) { num::fmt_kg(r.ler()).esc(w) }
    NUM_PRIMEIRO(r, w) { num::primeiro_num(r.texto()).esc(w) }
    NUM_TOPO(r, w) { num::topo_alvo(r.texto()).esc(w) }
    NUM_JS(r, w) { num::js(r.ler()).esc(w) }
    DATA_TEXTO(r, w) {
        let (formato, ms, z) = (r.u8(), r.ler(), zona(r.texto()));
        let f = [
            datas::f_data, datas::f_data_ano, datas::f_mes, datas::f_hora, datas::f_hora_seg, datas::f_hoje, datas::dt_local, datas::iso_minutos,
            datas::iso_dia,
        ][formato as usize];
        f(ms, &z).esc(w)
    }
    DATA_SEMANA(r, w) { datas::semana(r.ler(), &zona(r.texto())).esc(w) }
    DATA_LER(r, w) { datas::ler_dt_local(r.texto(), &zona(r.texto())).esc(w) }
    DURACAO_TEXTO(r, w) {
        match r.u8() { 0 => datas::fmt_dur(r.ler()), 1 => datas::fmt_relogio(r.ler()), _ => datas::fmt_desc(r.ler::<i64>() as i32) }.esc(w)
    }

    // textos
    TEXTO_SEM_ACENTOS(r, w) { texto::sem_acentos(r.texto()).esc(w) }
    TEXTO_COMPARAR(r, w) { (texto::comparar(r.texto(), r.texto()) as i32).esc(w) }
    TEXTO_ORDENAR(r, w) {
        let l: Vec<String> = r.ler();
        rotinas::ordenar(&l.into_iter().map(|n| (0, n)).collect::<Vec<_>>()).esc(w)
    }

    // biblioteca
    BIBLIOTECA_EXERCICIOS(_r, w) { BIBLIOTECA.esc(w) }
    BIBLIOTECA_LISTAS(_r, w) {
        for l in [&bigorna_nucleo::biblioteca::GRUPOS[..], &bigorna_nucleo::biblioteca::EQUIPAMENTOS[..]] {
            l.iter().map(|t| (*t).to_owned()).collect::<Vec<_>>().esc(w);
        }
        bigorna_nucleo::biblioteca::PCT_CORPORAL.iter().map(|(s, p)| ((*s).to_owned(), *p)).collect::<Vec<_>>().esc(w)
    }
    BIBLIOTECA_ROTINAS(_r, w) {
        ROTINAS_EXEMPLO.len().esc(w);
        for (nome, exs) in ROTINAS_EXEMPLO {
            nome.esc_texto(w);
            exs.iter().map(|(id, n, reps)| ((*id).to_owned(), *n, (*reps).to_owned())).collect::<Vec<_>>().esc(w);
        }
    }
    BIBLIOTECA_HEVY(_r, w) { esc_pares(bigorna_nucleo::biblioteca::HEVY.into_iter(), w) }
    CATALOGO_NOVO(r, w) { guardar(Objeto::Catalogo(Arc::new(Catalogo::novo(r.ler())))).esc(w) }
    CATALOGO_VISIVEIS(r, w) { catalogo(r).visiveis().to_vec().esc(w) }
    CATALOGO_PESQUISAR(r, w) {
        let c = catalogo(r);
        let (q, g, e, usos): (String, String, String, Vec<String>) = r.ler();
        c.pesquisar(&q, &g, &e, usos.iter().map(String::as_str)).esc(w)
    }

    // histórico
    ANALISE_NOVA(r, w) {
        let c = catalogo(r);
        let (t, m, d): (Vec<Arc<Treino>>, Vec<Medida>, Definicoes) = r.ler();
        guardar(Objeto::Analise(Arc::new(Analise::nova(t, &m, d, c)))).esc(w)
    }
    ANALISE_ORDEM(r, w) { analise(r).ordem.esc(w) }
    ANALISE_PESO(r, w) { analise(r).peso_em(r.ler()).esc(w) }
    ANALISE_ESTAT(r, w) { analise(r).estat(&r.ler::<Treino>(), r.ler()).esc(w) }
    ANALISE_ESTATS(r, w) { let a = analise(r); a.treinos.iter().map(|t| a.estat(t, false)).collect::<Vec<_>>().esc(w) }
    ANALISE_ULTIMO(r, w) { analise(r).ultimo(r.texto(), r.ler(), r.ler::<Option<String>>().as_deref()).esc(w) }
    ANALISE_JA_FEITO(r, w) { analise(r).ja_feito(r.texto(), r.ler(), r.ler::<Option<String>>().as_deref()).esc(w) }
    ANALISE_SESSOES(r, w) {
        let a = analise(r);
        let l = a.sessoes_recentes(r.texto(), r.ler::<Option<String>>().as_deref(), r.ler());
        l.into_iter().map(|s| s.into_iter().cloned().collect::<Vec<Serie>>()).collect::<Vec<_>>().esc(w)
    }
    ANALISE_OCORRENCIAS(r, w) { analise(r).ocorrencias(r.texto()).esc(w) }
    ANALISE_MELHOR_ANTES(r, w) { analise(r).melhor_antes(r.texto(), r.ler(), r.ler(), r.ler::<Option<String>>().as_deref()).esc(w) }
    ANALISE_RECORDES(r, w) { analise(r).recordes(&r.ler()).esc(w) }
    ANALISE_RECORDE_VIVO(r, w) { esc_recorde(&analise(r).recorde_ao_vivo(&r.ler(), r.ler(), r.ler()), w) }

    // séries
    SERIE_TEXTO(r, w) { textos::de(r.ler(), r.ler::<Option<Serie>>().as_ref()).esc(w) }
    SERIE_EXTRA(r, w) { textos::extra(&r.ler()).esc(w) }
    SERIE_DETALHE(r, w) { textos::detalhe(r.ler(), &r.ler()).esc(w) }
    SERIE_ROTULOS(r, w) {
        let l: Vec<TipoSerie> = r.ler();
        textos::rotulos(&l.into_iter().map(Serie::por_fazer).collect::<Vec<_>>()).esc(w)
    }
    SERIE_1RM(r, w) { textos::e1rm(&r.ler()).esc(w) }
    SERIE_PRINCIPAL(r, w) { textos::principal(r.ler(), &r.ler()).esc(w) }
    SERIE_VOLUME(r, w) { textos::vol_total(&r.ler(), &r.ler(), r.ler()).esc(w) }

    // supersets
    SS_NORMALIZAR(r, w) { let mut l: Vec<Option<String>> = r.ler(); com_ids(w, |novo, w| { supersets::normalizar(&mut l, novo); l.esc(w) }) }
    SS_ALTERNAR(r, w) { let (mut l, i): (Vec<Option<String>>, usize) = r.ler(); com_ids(w, |novo, w| { supersets::alternar(&mut l, i, novo); l.esc(w) }) }
    SS_TIRAR(r, w) { let (mut l, i): (Vec<Option<String>>, usize) = r.ler(); com_ids(w, |novo, w| { supersets::tirar(&mut l, i, novo); l.esc(w) }) }
    SS_LIGADO(r, w) { supersets::ligado(&r.ler::<Vec<Option<String>>>(), r.ler()).esc(w) }
    SS_LETRAS(r, w) { supersets::letras(&r.ler::<Vec<Option<String>>>()).into_iter().map(|(s, l)| (s, i32::from(l))).collect::<Vec<_>>().esc(w) }
    SS_MOVER(r, w) { let mut l = posicoes(r); com_ids(w, |novo, w| { em_curso::mover(&mut l, r.ler(), r.ler(), novo); esc_posicoes(l, w) }) }
    SS_REMOVER(r, w) { let mut l = posicoes(r); com_ids(w, |novo, w| { em_curso::remover(&mut l, r.ler(), novo); esc_posicoes(l, w) }) }

    // treino em curso
    TREINO_EX_NOVO(r, w) { analise(r).novo_ex_treino(r.texto(), r.ler::<Option<AlvoEx>>().as_ref()).esc(w) }
    TREINO_COMECAR(r, w) { analise(r).comecar(r.ler(), r.ler(), &r.ler::<Vec<AlvoEx>>(), r.ler(), r.ler()).esc(w) }
    TREINO_SERIE_ANTERIOR(r, w) {
        let (prev, e, j): (ExTreino, ExTreino, usize) = r.ler();
        em_curso::serie_anterior(Some(&prev), &e, j).map(|s| prev.series.iter().position(|x| std::ptr::eq(x, s)).expect("é desta lista") as i32).esc(w)
    }
    TREINO_ANTERIOR(r, w) { analise(r).anterior(&r.ler(), r.ler(), r.ler(), r.ler()).esc(w) }
    TREINO_PLACEHOLDER(r, w) { analise(r).placeholder(&r.ler(), r.ler(), r.ler(), r.ler::<Campo>(), r.ler()).esc(w) }
    TREINO_LINHAS(r, w) {
        let l = analise(r).linhas(&r.ler(), r.ler(), r.ler(), r.ler());
        l.len().esc(w);
        for x in l {
            x.rotulo.esc(w);
            x.descricao.esc(w);
            x.anterior.esc(w);
            x.texto_anterior.esc(w);
            x.placeholders.esc(w);
            x.recorde.esc(w);
            x.extra.esc(w);
        }
    }
    TREINO_USAR_ANTERIOR(r, w) { let a = analise(r); mudar(r, w, |t, r| a.usar_anterior(t, r.ler(), r.ler(), r.ler())) }
    TREINO_NOVA_SERIE(r, w) { let a = analise(r); mudar(r, w, |t, r| a.nova_serie(t, r.ler())) }
    TREINO_ALTERNAR_FEITO(r, w) { let a = analise(r); let b: Treino = r.ler(); esc_marcar(&b, &a.alternar_feito(b.clone(), r.ler(), r.ler(), r.ler()), w) }
    TREINO_MARCAR(r, w) { let a = analise(r); let b: Treino = r.ler(); esc_marcar(&b, &a.marcar(b.clone(), r.ler(), r.ler(), r.ler()), w) }
    TREINO_SUGESTAO(r, w) { analise(r).sugestao(&r.ler(), r.ler(), r.ler()).esc(w) }
    TREINO_DICA_SUGESTAO(r, w) { analise(r).dica_sugestao(&r.ler(), r.ler(), r.ler()).esc(w) }
    TREINO_AQUECIMENTO(r, w) { analise(r).aquecimento(&r.ler(), r.ler(), r.ler()).esc(w) }
    TREINO_DICA_AQUECIMENTO(r, w) { analise(r).dica_aquecimento(&r.ler(), r.ler(), r.ler()).esc(w) }
    TREINO_SERIES_AQUECIMENTO(r, w) { em_curso::series_aquecimento(r.ler()).esc(w) }
    TREINO_TEXTO_AQUECIMENTO(r, w) { em_curso::texto_aquecimento(&r.ler::<Vec<Serie>>()).esc(w) }
    TREINO_JUNTAR_EXS(r, w) { let a = analise(r); mudar(r, w, |t, r| a.adicionar_exercicios(t, &r.ler::<Vec<String>>())) }
    TREINO_TROCAR_EX(r, w) { let a = analise(r); com_ids(w, |novo, w| mudar(r, w, |t, r| a.trocar_exercicio(t, r.ler(), r.texto(), novo))) }
    TREINO_META_EX(r, w) { em_curso::meta_exercicio(&r.ler(), r.ler()).esc(w) }
    TREINO_PROXIMA(r, w) { analise(r).proxima_serie(&r.ler()).esc(w) }
    TREINO_CONTAGEM(r, w) { em_curso::contagem(&r.ler()).esc(w) }
    TREINO_CONSTRUIR(r, w) {
        let a = analise(r);
        com_ids(w, |novo, w| mudar(r, w, |t, r| a.construir(t, r.ler(), r.ler(), r.ler(), novo)))
    }
    TREINO_PREPARAR_FIM(r, w) {
        let (a, b): (_, Treino) = (analise(r), r.ler());
        com_ids(w, |novo, w| {
            let x = a.preparar_terminar(b.clone(), r.ler(), r.ler(), r.ler(), &r.ler::<Vec<Rotina>>(), novo);
            esc_treino(&b, &x.treino, w);
            x.recordes.esc(w);
            x.nomes.esc(w);
            x.duracao.esc(w);
            x.volume.esc(w);
            x.series.esc(w);
            x.check_preench.esc(w);
            x.aviso.esc(w);
            x.rotina.esc(w);
        })
    }
    TREINO_FINALIZAR(r, w) {
        let a = analise(r);
        com_ids(w, |novo, w| mudar(r, w, |t, r| a.finalizar(t, r.ler(), r.ler(), r.texto(), r.ler(), novo)))
    }
    TREINO_GUARDAR_EDICAO(r, w) {
        let (a, b): (_, Treino) = (analise(r), r.ler());
        com_ids(w, |novo, w| {
            let t = a.guardar_edicao(b.clone(), novo);
            t.is_some().esc(w);
            if let Some(t) = t { esc_treino(&b, &t, w) }
        })
    }
    TREINO_PREPARAR_EDICAO(r, w) { mudar(r, w, |t, _| em_curso::preparar_edicao(t)) }
    TREINO_MUDAR_DURACAO(r, w) { mudar(r, w, |t, r| em_curso::mudar_duracao(t, r.texto())) }

    // rotinas
    ROTINAS_ORDENAR(r, w) { rotinas::ordenar(&r.ler::<Vec<(i32, String)>>()).esc(w) }
    ROTINAS_REORDENAR(r, w) {
        let (l, ids): (Vec<(String, i32)>, Vec<String>) = r.ler();
        rotinas::reordenar(&l, &ids.iter().map(String::as_str).collect::<Vec<_>>()).esc(w)
    }
    ROTINAS_MOVER(r, w) { rotinas::mover(&r.ler::<Vec<(String, i32)>>(), r.texto(), r.ler()).esc(w) }
    ROTINAS_ARRASTAR(r, w) { rotinas::arrastar(&r.ler::<Vec<(String, i32)>>(), r.ler(), r.ler()).esc(w) }
    ROTINAS_PROXIMA_ORDEM(r, w) { rotinas::proxima_ordem(r.ler::<Vec<i32>>().into_iter()).esc(w) }
    ROTINAS_EXEMPLOS(r, w) { com_ids(w, |novo, w| rotinas::exemplos(r.ler(), novo).esc(w)) }
    ROTINAS_DE_TREINO(r, w) { rotinas::de_treino(&r.ler()).esc(w) }
    ROTINAS_ATUALIZADA(r, w) { rotinas::atualizada(&r.ler(), &r.ler()).esc(w) }
    ROTINAS_MUDOU(r, w) { rotinas::estrutura_mudou(&r.ler(), &r.ler()).esc(w) }
    ROTINAS_LER_SERIES(r, w) { rotinas::ler_series(r.texto()).esc(w) }
    ROTINAS_META(r, w) { let c = catalogo(r); rotinas::meta(&r.ler::<Vec<String>>(), &c).esc(w) }

    // progresso
    PROGRESSO_NOVO(r, w) {
        let p = Arc::new(Progresso::novo(&analise(r), r.ler(), &zona(r.texto())));
        guardar(Objeto::Progresso(p.clone())).esc(w);
        (p.total, p.este_mes, p.semanas_seguidas, p.horas).esc(w);
        p.numeros.esc(w);
        p.inicio_semana.esc(w);
        p.desde.esc(w);
        p.atual.esc(w);
        p.anterior.esc(w);
        p.mosaicos.esc(w);
        p.musculos.esc(w);
        p.semanas.esc(w);
        p.musculos30.esc(w);
        p.top.len().esc(w);
        for x in &p.top {
            (x.ex_id.clone(), x.nome.clone(), x.sigla.clone(), x.treinos, x.melhor.clone(), x.sub.clone()).esc(w);
        }
    }
    PROGRESSO_BARRAS(r, w) { progresso(r).barras(r.u8()).esc(w) }
    PROGRESSO_CALENDARIO(r, w) { progresso(r).calendario(r.ler()).esc(w) }
    PROGRESSO_DIA(r, w) { progresso(r).treinos_do_dia(r.ler()).to_vec().esc(w) }
    PROGRESSO_KG_T(r, w) { est::kg_t(r.ler()).esc(w) }
    PROGRESSO_TEXTO_BARRA(r, w) { est::texto_barra(r.u8(), r.ler()).esc(w) }
    EXERCICIO_NOVO(r, w) {
        let p = Arc::new(ProgressoExercicio::novo(r.texto(), &analise(r), zona(r.texto())));
        guardar(Objeto::Exercicio(p.clone())).esc(w);
        p.subtitulo().esc(w);
        p.sessoes.is_empty().esc(w);
        p.recordes().esc(w);
    }
    EXERCICIO_SERIE(r, w) { exercicio(r).serie(Metrica::TODAS[r.u8() as usize]).esc(w) }
    EXERCICIO_HISTORICO(r, w) { exercicio(r).historico().esc(w) }
    EXERCICIO_VALOR(r, w) { Metrica::TODAS[r.u8() as usize].valor(r.ler::<Vec<Serie>>().iter()).esc(w) }
    GRAFICO_ESCALA(r, w) { est::escala(r.ler::<Vec<f64>>().into_iter()).esc(w) }
    GRAFICO_GRELHA(r, w) { est::valores_grelha(r.ler(), r.ler(), r.ler()).esc(w) }
    GRAFICO_ROTULO(r, w) { est::rotulo_data(r.ler(), r.ler(), &zona(r.texto())).esc(w) }
    GRAFICO_DESENHAR(r, w) {
        let pontos: Vec<(i64, f64)> = r.ler();
        est::desenhar(&pontos, r.ler(), r.ler(), r.texto(), r.ler(), r.ler(), &zona(r.texto())).esc(w)
    }
    MEDIDAS_ULTIMOS(r, w) { est::ultimos(&r.ler::<Vec<Medida>>()).into_iter().map(|(c, v)| (i32::from(c), v)).collect::<Vec<_>>().esc(w) }
    MEDIDAS_VARIACAO(r, w) { est::variacao(&r.ler::<Vec<Medida>>(), r.ler(), &zona(r.texto())).esc(w) }
    MEDIDAS_MOSAICOS(r, w) {
        est::mosaicos_medidas(&r.ler::<Vec<Medida>>(), &zona(r.texto())).into_iter().map(|(c, v, t)| (i32::from(c), v, t)).collect::<Vec<_>>().esc(w)
    }
    MEDIDAS_TEXTO(r, w) { est::texto_registo(&r.ler()).esc(w) }
    MEDIDAS_CARTAO(r, w) { est::cartao_medidas(&r.ler::<Vec<Medida>>(), &zona(r.texto())).esc(w) }
    MEDIDAS_CRIAR(r, w) {
        let (id, dia, notas, textos, agora): (String, Option<i64>, String, Vec<Option<String>>, i64) = r.ler();
        est::criar_medida(id, dia, &notas, &textos, agora, &zona(r.texto())).esc(w)
    }

    // ficheiros
    CSV_TREINOS(r, w) { let c = catalogo(r); csv::treinos(&r.ler::<Vec<Arc<Treino>>>(), &c, &zona(r.texto())).esc(w) }
    CSV_MEDIDAS(r, w) { csv::medidas(&r.ler::<Vec<Medida>>(), &zona(r.texto())).esc(w) }
    CSV_CELULA(r, w) { csv::celula(r.texto()).esc_texto(w) }
    HEVY_LER_CSV(r, w) { let t = hevy::ler_csv(r.texto()); t.cab.esc(w); t.linhas.esc(w) }
    HEVY_DATA(r, w) { hevy::data(r.texto(), &zona(r.texto())).esc(w) }
    HEVY_ID(r, w) { hevy::id_exercicio(r.texto()).esc(w) }
    HEVY_SLUG(r, w) { texto::slug(r.texto()).esc(w) }
    HEVY_RESUMO(r, w) { texto::resumo_hash(r.texto()).esc(w) }
    HEVY_CONVERTER(r, w) {
        let (linhas, ids): (Vec<Vec<(String, String)>>, Vec<String>) = r.ler();
        let z = zona(r.texto());
        com_ids(w, |novo, w| {
            let c = hevy::converter(&hevy::tabela_de_mapas(linhas), &ids.iter().map(String::as_str).collect(), &z, novo);
            c.treinos.esc(w);
            c.novos.esc(w);
            c.ignoradas.esc(w);
        })
    }
    HEVY_ANALISAR(r, w) {
        let t = hevy::ler_csv(r.texto());
        let (exercicios, treinos, rotinas): (Vec<String>, Vec<String>, Vec<String>) = r.ler();
        let z = zona(r.texto());
        com_ids(w, |novo, w| {
            let c = hevy::converter(&t, &exercicios.iter().map(String::as_str).collect(), &z, novo);
            let x = hevy::resumir(&c.treinos, &treinos.iter().map(String::as_str).collect(), &rotinas.iter().map(String::as_str).collect());
            c.treinos.esc(w);
            c.novos.esc(w);
            (c.ignoradas, x.repetidos, x.exercicios, x.series, x.inicio, x.fim, x.sugestoes).esc(w);
        })
    }
    HEVY_PACOTE(r, w) {
        let (imp, novos, escolhidas): (Vec<Arc<Treino>>, Vec<Arc<Exercicio>>, Vec<Treino>) = r.ler();
        let (treinos, exercicios): (Vec<Arc<Treino>>, Vec<Arc<Exercicio>>) = r.ler();
        let (prs, cat) = hevy::recordes_importados(&imp, novos, treinos, exercicios);
        prs.esc(w);
        escolhidas.iter().map(|t| hevy::para_rotina(t, &cat)).collect::<Vec<Vec<ExRotina>>>().esc(w)
    }
    COPIA_LER(r, w) {
        match copias::ler(r.texto()) {
            Err(e) => { false.esc(w); e.esc_texto(w) }
            Ok(c) => {
                true.esc(w);
                c.v2.esc(w);
                c.exportado.esc(w);
                c.contas.len().esc(w);
                for x in c.contas {
                    x.nome.esc(w);
                    x.perfil.esc(w);
                    x.pacote.esc(w);
                    x.ignorados.esc(w);
                }
            }
        }
    }
    COPIA_ESCREVER(r, w) {
        let (rotinas, treinos, exercicios, medidas): (Vec<Rotina>, Vec<Treino>, Vec<Exercicio>, Vec<Medida>) = r.ler();
        let (def, notas_ex, ativo, conta, agora): (Definicoes, Notas, Option<Treino>, Option<String>, i64) = r.ler();
        let e = copias::ParaCopiar {
            rotinas: &rotinas, treinos: &treinos, exercicios: &exercicios, medidas: &medidas, def: &def, notas_ex: &notas_ex, ativo: &ativo,
        };
        copias::escrever(&e, &conta, agora, &zona(r.texto())).esc(w)
    }

    // sincronização
    ARMAZEM_NOVO(r, w) { guardar(Objeto::Armazem(Arc::new(Mutex::new(Armazem::novo(r.texto()))))).esc(w) }
    ARMAZEM_APAGAR(r, w) { trinco(&armazem(r)).apagar().err().map(|e| e.to_string()).esc(w) }
    MOTOR_ABRIR(r, w) {
        let (m, e) = Motor::abrir(&mut trinco(&armazem(r)));
        let ha_dados = !m.vazio();
        guardar(Objeto::Motor(Arc::new(Mutex::new(m)))).esc(w);
        ha_dados.esc(w);
        esc_efeitos(&e, &[], w)
    }
    MOTOR_ESTADO(r, w) { let m = motor(r); let m = trinco(&m); (m.por_enviar(), m.cursor()).esc(w) }
    MOTOR_ESCREVER(r, w) {
        let m = motor(r);
        let (agora, pronto, ignorar_iguais, n): (i64, bool, bool, usize) = r.ler();
        let itens: Vec<_> = (0..n)
            .map(|_| {
                let (c, id): (Colecao, String) = r.ler();
                (Chave { colecao: c, id }, r.ler::<bool>().then(|| ler_valor(c, r)))
            })
            .collect();
        let escritos: Vec<_> = itens.iter().map(|x| x.1.clone()).collect();
        let e = trinco(&m).escrever(agora, itens, pronto, ignorar_iguais);
        esc_efeitos(&e, &escritos.iter().map(endereco).collect::<Vec<_>>(), w)
    }
    MOTOR_NOTAS(r, w) {
        let (m, agora, l) = (motor(r), r.ler(), r.ler::<Vec<(String, Option<String>)>>());
        let e = trinco(&m).editar_notas(agora, l.into_iter().collect());
        esc_efeitos(&e, &[], w)
    }
    MOTOR_ATIVO_PRONTO(r, w) { trinco(&motor(r)).ativo_pronto().esc(w) }
    MOTOR_RONDA(r, _w) { trinco(&motor(r)).comecar_ronda(r.ler(), r.ler()) }
    MOTOR_LARGAR(r, _w) { trinco(&motor(r)).largar_ronda() }
    MOTOR_PEDIDO(r, w) {
        let (corpo, e) = trinco(&motor(r)).pedido();
        corpo.esc(w);
        esc_efeitos(&e, &[], w)
    }
    MOTOR_RESPOSTA(r, w) {
        let e = trinco(&motor(r)).resposta(r.ler(), r.texto());
        e.is_some().esc(w);
        if let Some(e) = e { esc_efeitos(&e, &[], w) }
    }
    MOTOR_RECUSADO(r, w) {
        let e = trinco(&motor(r)).pedido_recusado(r.texto());
        e.is_some().esc(w);
        if let Some(e) = e { esc_efeitos(&e, &[], w) }
    }
    MOTOR_EVENTO(r, w) {
        let (a, e) = trinco(&motor(r)).evento(r.ler(), r.texto());
        w.push(a as u8);
        esc_efeitos(&e, &[], w)
    }
    MOTOR_GRAVAR(r, w) { let m = motor(r); sinc::gravar(&m, &mut trinco(&armazem(r))).err().esc(w) }
}
