//! Dados de uma conta guardados no telemóvel, numa pasta:
//! - `base.jsonl`: `{"gen":G,"cursor":N}` e depois uma linha por documento `{"c":coleção,"i":id,"t":ts,"x":apagado,"d":{…}}`.
//!   Só se escreve ao compactar.
//! - `diario.jsonl`: `{"gen":G}` e depois documentos e marcas `{"cursor":N}`, acrescentados a cada sincronização. Só conta
//!   se `G` for o da base: uma compactação interrompida nunca repõe documentos antigos por cima dos novos.
//! - `pendentes.json`: a fila de envio inteira.
//!
//! Uma alteração recebida custa uma linha, não o histórico todo. O que não se consegue ler conta como inexistente: o
//! cursor fica para trás e o servidor reenvia.

use std::collections::BTreeMap;
use std::fmt::Write as _;
use std::fs::{self, File, OpenOptions};
use std::io::{self, Write};
use std::path::{Path, PathBuf};

use indexmap::IndexMap;

use super::documentos::{Base, Chave, Colecao};
use super::protocolo::Campos;
use crate::modelo::{Notas, ParaJson, texto_json};

/// O diário só é compactado depois de passar este tamanho (e o da base).
const MIN_COMPACTAR: u64 = 512 * 1024;

/// Notas fixas mudadas: exercício → texto, ou None para apagar.
pub type Edicoes = BTreeMap<String, Option<String>>;

/// Alteração local à espera de ser enviada.
#[derive(Clone, Debug, PartialEq)]
pub struct PorEnviar {
    pub chave: Chave,
    pub ts: i64,
    pub apagado: bool,
    pub dados: Option<String>,
    pub notas: Option<Edicoes>,
}

#[derive(Default)]
pub struct Guardado {
    pub docs: IndexMap<Chave, Base>,
    pub cursor: i64,
    pub pendentes: Vec<PorEnviar>,
}

pub struct Armazem {
    pasta: PathBuf,
    gen_base: i64,
    bytes_base: u64,
    bytes_diario: u64,
}

impl Armazem {
    pub fn novo(pasta: &str) -> Armazem {
        Armazem { pasta: pasta.into(), gen_base: 0, bytes_base: 0, bytes_diario: 0 }
    }

    /// Chamar antes de escrever: é aqui que se fica a saber a geração e os tamanhos dos ficheiros.
    pub fn ler(&mut self) -> Guardado {
        let mut g = Guardado::default();
        (self.gen_base, self.bytes_base, self.bytes_diario) = (0, 0, 0);
        if let Some(t) = ler_texto(&self.pasta.join("base.jsonl")) {
            self.bytes_base = t.len() as u64;
            let mut linhas = t.lines().filter_map(Campos::ler);
            if let Some(cab) = linhas.next() {
                self.gen_base = cab.numero("gen").unwrap_or(0);
                g.cursor = cab.numero("cursor").unwrap_or(0);
            }
            linhas.for_each(|l| ler_doc(&l, &mut g));
        }
        let diario = self.pasta.join("diario.jsonl");
        if let Some(t) = ler_texto(&diario) {
            let mut linhas = t.lines().filter_map(Campos::ler);
            if linhas.next().and_then(|cab| cab.numero("gen")) == Some(self.gen_base) {
                self.bytes_diario = t.len() as u64;
                for l in linhas {
                    if let Some(n) = l.numero("cursor") {
                        g.cursor = n;
                    }
                    ler_doc(&l, &mut g);
                }
                // Uma última linha cortada (falha de energia) não pode estragar a que se escrever a seguir.
                if !t.ends_with('\n') && self.acrescentar_texto("\n").is_err() {
                    self.bytes_diario = u64::MAX / 2; // reescrever tudo na próxima gravação
                }
            } else {
                let _ = fs::remove_file(&diario);
            }
        }
        g.pendentes = ler_texto(&self.pasta.join("pendentes.json")).and_then(|t| ler_pendentes(&t)).unwrap_or_default();
        g
    }

    fn acrescentar_texto(&mut self, t: &str) -> io::Result<()> {
        let mut f = OpenOptions::new().append(true).create(true).open(self.pasta.join("diario.jsonl"))?;
        f.write_all(t.as_bytes())?;
        f.sync_data()?;
        self.bytes_diario += t.len() as u64;
        Ok(())
    }

    /// Junta documentos confirmados e o novo cursor.
    pub fn acrescentar(&mut self, docs: &[(Chave, Base)], cursor: i64) -> io::Result<()> {
        fs::create_dir_all(&self.pasta)?;
        let mut s = String::new();
        if self.bytes_diario == 0 {
            let _ = fs::remove_file(self.pasta.join("diario.jsonl"));
            let _ = writeln!(s, "{{\"gen\":{}}}", self.gen_base);
        }
        docs.iter().for_each(|(c, d)| esc_doc(c, d, &mut s));
        let _ = writeln!(s, "{{\"cursor\":{cursor}}}");
        self.acrescentar_texto(&s)
    }

    /// Reescreve a base inteira (compactação).
    pub fn reescrever(&mut self, docs: &[(Chave, Base)], cursor: i64) -> io::Result<()> {
        let mut s = format!("{{\"gen\":{},\"cursor\":{cursor}}}\n", self.gen_base + 1);
        docs.iter().for_each(|(c, d)| esc_doc(c, d, &mut s));
        self.escrever_atomico("base.jsonl", &s)?;
        self.gen_base += 1;
        self.bytes_base = s.len() as u64;
        self.bytes_diario = 0;
        let _ = fs::remove_file(self.pasta.join("diario.jsonl"));
        Ok(())
    }

    pub fn precisa_compactar(&self) -> bool {
        self.bytes_diario > self.bytes_base.max(MIN_COMPACTAR)
    }

    pub fn gravar_pendentes(&self, l: &[PorEnviar]) -> io::Result<()> {
        if l.is_empty() {
            return apagar(&self.pasta.join("pendentes.json"));
        }
        let mut s = String::from("{\"pendentes\":[");
        for (i, p) in l.iter().enumerate() {
            let _ = write!(
                s,
                "{}{{\"colecao\":\"{}\",\"id\":\"{}\",\"ts\":{},\"apagado\":{}",
                if i > 0 { "," } else { "" },
                p.chave.colecao.cod(),
                p.chave.id,
                p.ts,
                p.apagado
            );
            if let Some(d) = &p.dados {
                let _ = write!(s, ",\"dados\":{d}");
            }
            if let Some(n) = &p.notas {
                s.push_str(",\"notas\":{");
                for (i, (k, v)) in n.iter().enumerate() {
                    if i > 0 {
                        s.push(',');
                    }
                    texto_json(k, &mut s);
                    s.push(':');
                    v.json(&mut s);
                }
                s.push('}');
            }
            s.push('}');
        }
        s.push_str("]}");
        self.escrever_atomico("pendentes.json", &s)
    }

    /// Apaga todos os dados da conta.
    pub fn apagar(&mut self) -> io::Result<()> {
        for f in ["base.jsonl", "diario.jsonl", "pendentes.json", "base.jsonl.tmp", "pendentes.json.tmp"] {
            apagar(&self.pasta.join(f))?;
        }
        (self.gen_base, self.bytes_base, self.bytes_diario) = (0, 0, 0);
        Ok(())
    }

    /// Ficheiro temporário + `fsync` + mudança de nome: um corte a meio deixa o ficheiro antigo intacto.
    fn escrever_atomico(&self, nome: &str, t: &str) -> io::Result<()> {
        fs::create_dir_all(&self.pasta)?;
        let tmp = self.pasta.join(format!("{nome}.tmp"));
        let mut f = File::create(&tmp)?;
        f.write_all(t.as_bytes())?;
        f.sync_all()?;
        fs::rename(tmp, self.pasta.join(nome))
    }
}

fn apagar(f: &Path) -> io::Result<()> {
    fs::remove_file(f).or_else(|e| if e.kind() == io::ErrorKind::NotFound { Ok(()) } else { Err(e) })
}

fn ler_texto(f: &Path) -> Option<String> {
    Some(String::from_utf8(fs::read(f).ok()?).unwrap_or_else(|e| String::from_utf8_lossy(e.as_bytes()).into_owned()))
}

fn ler_doc(l: &Campos, g: &mut Guardado) {
    let (Some(colecao), Some(id)) = (l.texto("c").and_then(|c| Colecao::de(&c)), l.texto("i")) else { return };
    let c = Chave { colecao, id };
    let d = Base::ler(&c, l.numero("t").unwrap_or(0), l.objeto("d").filter(|_| !l.sim("x")));
    g.docs.insert(c, d);
}

fn esc_doc(c: &Chave, d: &Base, s: &mut String) {
    let _ = write!(s, "{{\"c\":\"{}\",\"i\":\"{}\",\"t\":{}", c.colecao.cod(), c.id, d.ts);
    match d.json() {
        Some(j) => {
            s.push_str(",\"d\":");
            s.push_str(&j);
        }
        None => s.push_str(",\"x\":true"),
    }
    s.push_str("}\n");
}

fn ler_pendentes(t: &str) -> Option<Vec<PorEnviar>> {
    let l = Campos::ler(t)?.lista("pendentes")?;
    let um = |p: &Campos| {
        let apagado = p.sim("apagado");
        let notas = p.bruto("notas").and_then(|n| serde_json::from_str::<Edicoes>(n).ok());
        let dados = p.objeto("dados").filter(|_| !apagado).map(str::to_owned);
        Some(PorEnviar { chave: p.chave("colecao", "id")?, ts: p.numero("ts")?, apagado, dados, notas })
    };
    Some(l.iter().filter_map(um).collect())
}

/// Notas da base com as alterações da fila por cima.
pub fn com_edicoes(base: &Notas, ed: &Edicoes) -> Notas {
    let mut n = base.clone();
    for (k, v) in ed {
        match v {
            Some(v) => n.insert(k.clone(), v.clone()),
            None => n.shift_remove(k),
        };
    }
    n
}

#[cfg(test)]
pub mod testes {
    use super::*;

    pub struct Pasta(pub PathBuf);
    impl Pasta {
        pub fn nova() -> Pasta {
            use std::sync::atomic::{AtomicU32, Ordering};
            static N: AtomicU32 = AtomicU32::new(0);
            let p = std::env::temp_dir().join(format!("bigorna-{}-{}", std::process::id(), N.fetch_add(1, Ordering::Relaxed)));
            fs::create_dir_all(&p).unwrap();
            Pasta(p)
        }
        fn escrever(&self, f: &str, t: &str) {
            fs::write(self.0.join(f), t).unwrap();
        }
        fn ler(&self, f: &str) -> Option<String> {
            fs::read_to_string(self.0.join(f)).ok()
        }
        fn abrir(&self) -> (Armazem, Guardado) {
            let mut a = Armazem::novo(self.0.to_str().unwrap());
            let g = a.ler();
            (a, g)
        }
    }
    impl Drop for Pasta {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    fn doc(id: &str, ts: i64, nome: Option<&str>) -> (Chave, Base) {
        let c = Chave::nova(Colecao::Rotinas, id);
        let d = Base::ler(&c, ts, nome.map(|n| format!("{{\"nome\":\"{n}\"}}")).as_deref());
        (c, d)
    }
    fn nomes(g: &Guardado) -> Vec<(String, Option<String>)> {
        g.docs.iter().map(|(c, d)| (c.id.clone(), d.json())).collect()
    }
    fn rot(id: &str, nome: &str) -> (String, Option<String>) {
        (id.into(), Some(format!("{{\"id\":\"{id}\",\"nome\":\"{nome}\",\"notas\":\"\",\"ordem\":0,\"exercicios\":[]}}")))
    }

    #[test]
    fn le_os_ficheiros_da_versao_em_kotlin() {
        let p = Pasta::nova();
        p.escrever(
            "base.jsonl",
            "{\"gen\":2,\"cursor\":7}\n{\"c\":\"rotinas\",\"i\":\"r1\",\"t\":5,\"d\":{\"nome\":\"a\"}}\n{\"c\":\"medidas\",\"i\":\"m\",\"t\":5,\"x\":true}\n",
        );
        p.escrever("diario.jsonl", "{\"gen\":2}\n{\"c\":\"rotinas\",\"i\":\"r2\",\"d\":{\"nome\":\"é\"}}\n{\"cursor\":9}\n");
        p.escrever(
            "pendentes.json",
            r#"{"pendentes":[{"colecao":"treinos","id":"t1","ts":10,"dados":{"inicio":5}},{"colecao":"treinos","id":"t2","ts":11,"apagado":true},{"colecao":"definicoes","id":"notas-ex","ts":12,"notas":{"e1":"x","e2":null}}]}"#,
        );
        let (_, g) = p.abrir();
        assert_eq!(g.cursor, 9);
        assert_eq!(nomes(&g), [rot("r1", "a"), ("m".into(), None), rot("r2", "é")]);
        let e = Edicoes::from([("e1".into(), Some("x".into())), ("e2".into(), None)]);
        assert_eq!(g.pendentes.len(), 3);
        assert_eq!(g.pendentes[0].dados.as_deref(), Some(r#"{"inicio":5}"#));
        assert!(g.pendentes[1].apagado && g.pendentes[2].notas == Some(e));
        // ida e volta
        let (a, _) = p.abrir();
        a.gravar_pendentes(&g.pendentes).unwrap();
        assert_eq!(p.abrir().1.pendentes, g.pendentes);
        a.gravar_pendentes(&[]).unwrap();
        assert!(p.ler("pendentes.json").is_none() && p.abrir().1.pendentes.is_empty());
    }

    #[test]
    fn diario_e_compactacao() {
        let p = Pasta::nova();
        let (mut a, _) = p.abrir();
        a.acrescentar(&[doc("r1", 1, Some("a")), doc("r2", 1, Some("b"))], 2).unwrap();
        a.acrescentar(&[doc("r1", 5, Some("a2")), doc("r2", 6, None)], 4).unwrap();
        let (mut a, g) = p.abrir();
        assert_eq!((g.cursor, nomes(&g)), (4, vec![rot("r1", "a2"), ("r2".into(), None)]));
        let velho = p.ler("diario.jsonl").unwrap();
        a.reescrever(&[doc("r1", 9, Some("novo"))], 7).unwrap();
        assert!(p.ler("diario.jsonl").is_none());
        // Corte de energia entre a mudança de nome da base e o apagar do diário: o velho reaparece e não conta.
        p.escrever("diario.jsonl", &velho);
        let (mut a, g) = p.abrir();
        assert_eq!((g.cursor, nomes(&g)), (7, vec![rot("r1", "novo")]));
        assert!(p.ler("diario.jsonl").is_none());
        a.acrescentar(&[doc("r2", 1, Some("x"))], 8).unwrap();
        assert_eq!(nomes(&p.abrir().1), [rot("r1", "novo"), rot("r2", "x")]);
    }

    #[test]
    fn linha_cortada_e_ficheiros_estragados() {
        let p = Pasta::nova();
        p.abrir().0.acrescentar(&[doc("r1", 1, Some("a"))], 3).unwrap();
        let bom = p.ler("diario.jsonl").unwrap();
        p.escrever("diario.jsonl", &format!("{bom}{{\"c\":\"rotinas\",\"i\":\"r2\",\"t\":2,\"d\":{{\"nom"));
        let (mut a, g) = p.abrir();
        assert_eq!((g.cursor, nomes(&g)), (3, vec![rot("r1", "a")]));
        a.acrescentar(&[doc("r3", 1, Some("c"))], 4).unwrap();
        assert_eq!(nomes(&p.abrir().1), [rot("r1", "a"), rot("r3", "c")], "a linha seguinte não se perde");
        // Documentos sem marca a seguir contam, mas o cursor não avança.
        p.escrever("diario.jsonl", &format!("{bom}{{\"c\":\"rotinas\",\"i\":\"r2\",\"t\":2,\"d\":{{\"nome\":\"b\"}}}}\n"));
        let g = p.abrir().1;
        assert_eq!((g.cursor, g.docs.len()), (3, 2));
        p.escrever("base.jsonl", "isto não é json\n{{{\n");
        p.escrever("pendentes.json", "[1,2");
        fs::remove_file(p.0.join("diario.jsonl")).unwrap();
        let g = p.abrir().1;
        assert!(g.cursor == 0 && g.docs.is_empty() && g.pendentes.is_empty());
    }

    #[test]
    fn compactar_quando_cresce_e_apagar() {
        let p = Pasta::nova();
        let (mut a, _) = p.abrir();
        let grande = "x".repeat(20_000);
        for i in 0..30 {
            assert!(!a.precisa_compactar() || i > 25);
            a.acrescentar(&[doc(&format!("r{i}"), 1, Some(&grande))], i).unwrap();
        }
        assert!(a.precisa_compactar() && p.abrir().0.precisa_compactar());
        let docs: Vec<_> = p.abrir().1.docs.into_iter().collect();
        a.reescrever(&docs, 300).unwrap();
        assert!(!a.precisa_compactar() && p.abrir().1.docs.len() == 30);
        a.apagar().unwrap();
        let g = p.abrir().1;
        assert!(g.docs.is_empty() && g.cursor == 0 && fs::read_dir(&p.0).unwrap().next().is_none());
    }
}
