# BIGorna Android — arquitetura

App Android nativa (Kotlin + Jetpack Compose + Material 3) que substitui a app web BIGorna.
Os dados vivem no **Firestore** (com cache local persistente: a app funciona sem rede) e sincronizam
em tempo real entre dispositivos. As contas usam **Firebase Authentication** (nome de utilizador + palavra-passe).

Especificações de origem (extraídas da app web, verbatim): `docs/spec/01-dados-servidor.md`,
`02-treino-rotinas.md`, `03-outros-ecras.md`, `04-design.md`. **São a fonte de verdade do comportamento.**

## Módulos

| módulo | o quê | depende de |
|---|---|---|
| `:core` | Kotlin puro (JVM, sem Android): modelos, biblioteca de exercícios, regras (volume, recordes, supersets, treino em curso, sobrecarga, aquecimento), estatísticas, importação Hevy, CSV, cópias JSON. Testado com JUnit 5 (`./gradlew :core:test`). | coroutines, serialization |
| `:app` | Android: Firebase, serviços (descanso, notificações), ViewModels, UI Compose. | `:core`, AndroidX, Compose, Firebase |

Regra: **toda a lógica que não precisa de Android vive no `:core`** e tem testes. A UI só desenha e chama funções.

## Pacotes

```
core/src/main/kotlin/pt/bigorna/core/
  modelo/Modelos.kt          modelos @Serializable (nomes de campos = app web)       [feito]
  dados/Repositorio.kt       interfaces Repositorio, Contas, Pacote, Sessao          [feito]
  dados/Formato.kt           JsonBigorna, Mapas (doc <-> Map para o Firestore)       [feito]
  util/                      Ids, Num (ler/formatar pt-PT), Datas (formatos pt-PT, durações), Constantes
  biblioteca/                Biblioteca (126 exercícios, grupos, equipamentos, PCT_CORPORAL, rotinas de exemplo),
                             Catalogo (resolução de ids), TiposEx (colunas/cabeçalhos por tipo)
  regras/                    Analise (índices do histórico, volume, pesoEm, recordes), TextoSerie,
                             Supersets, TreinoEmCurso (começar, anterior, placeholders, marcar, sugestão,
                             aquecimento, terminar), Rotinas (ordem, atualizar a partir de treino)
  estatisticas/              Progresso (números, semana, calendário, 12 semanas, séries por músculo,
                             por exercício, séries do gráfico), Medidas
  io/                        HevyCsv (importar), HevyNomes (tabela de 87 nomes), Csv (exportar treinos e
                             medidas), Copias (ler treinos-v1 / treinos-v2, escrever treinos-v1)

app/src/main/java/pt/bigorna/app/
  BigornaApp.kt              Application: Firebase + cache persistente do Firestore
  MainActivity.kt            edge-to-edge, splash, tema, raiz da UI
  dados/                     FirestoreRepositorio, FirebaseContas, Contentor (injeção manual)
  servico/                   Descanso (temporizador + notificação + alarme), Avisos (som, vibração)
  ui/tema/                   cores claro/escuro + cor de destaque, tipografia (fontes), formas, grão
  ui/comp/                   componentes partilhados (botões, cabeçalho com barra, folhas/diálogos, campos,
                             menus •••, aviso/toast, gráfico de linhas, gráfico de barras, ícones)
  ui/nav/                    Navegacao (rotas + pilha "Rotinas é a base"), Raiz (barra de baixo, deslizar
                             entre secções, faixa "treino em curso", barra de descanso, aviso de recorde)
  ui/treino/                 Treinar, treino em curso / edição de treino passado, terminar
  ui/rotinas/                lista, ordenar, editor
  ui/exercicios/             lista, seletor, formulário, detalhe/progresso do exercício
  ui/historico/              lista e detalhe
  ui/progresso/              progresso, medidas
  ui/definicoes/             definições, perfil, contas (admin), importar/exportar
  ui/conta/                  entrar / criar conta, bem-vindo
```

## Contrato do `:core` usado por vários módulos

Assinaturas fixas (o resto é livre dentro de cada pacote):

```kotlin
// util
object Ids { fun novo(): String; fun superset(): String /* "s"+novo() */; fun exercicio(): String /* "c-"+novo() */ }
object Num {
    fun ler(texto: String?): Double?                 // "12,5" -> 12.5 ; "" -> null (= num() da web)
    fun fmtN(n: Double?, casas: Int = 2): String     // pt-PT, vírgula, sem zeros à direita, milhares só >= 10 000
    fun fmtKg(n: Double?): String                    // fmtN(n,1) com espaço normal
    fun primeiroNum(t: String?): Double?
    fun topoAlvo(t: String?): Double?
}
object Datas {                                        // fuso: ZoneId.systemDefault(), Locale("pt","PT")
    fun fData(ms: Long): String; fun fDataAno(ms: Long): String; fun fMes(ms: Long): String
    fun fHora(ms: Long): String; fun fHoraSeg(ms: Long): String; fun fHoje(ms: Long): String
    fun fmtDur(ms: Long): String; fun fmtRelogio(ms: Long): String; fun fmtDesc(seg: Int): String
    fun semana(ms: Long): Long                        // 00:00 local da segunda-feira
}
// biblioteca
object Biblioteca {
    val EXERCICIOS: List<Exercicio>                   // base = true, ids "b-..."
    val GRUPOS: List<String>; val EQUIPAMENTOS: List<String>
    val PCT_CORPORAL: Map<String, Double>             // slug -> fração
    val ROTINAS_EXEMPLO: List<Rotina>
}
class Catalogo(proprios: List<Exercicio>) {           // construir uma vez por Estado
    fun ex(id: String): Exercicio                     // nunca falha: "Exercício removido"
    val visiveis: List<Exercicio>                     // biblioteca + próprios não apagados, ordem Collator pt
}
object TiposEx {
    fun colunas(t: TipoEx): List<CampoSerie>; fun opcionais(t: TipoEx): Set<CampoSerie>
    fun cabecalho(c: CampoSerie): String; fun nome(t: TipoEx): String
}
// regras
class Analise(estado: Estado, catalogo: Catalogo) {  // índices pré-calculados; construir uma vez por Estado
    fun pesoEm(ms: Long): Double
    fun volume(t: Treino): Double
    fun ultimo(exId: String, antesDe: Long = Long.MAX_VALUE, semId: String? = null): ExTreino?
    fun melhorAntes(exId: String, tipo: TipoEx, antesDe: Long, semId: String?): Double
    fun recordes(t: Treino): Map<Int, Int>           // índice do exercício -> índice da série recorde
}
object Recordes { fun e1rm(s: Serie): Double; fun principal(tipo: TipoEx, s: Serie): Double }
object TextoSerie { fun de(tipo: TipoEx, s: Serie?): String }
```

## Dados no Firestore

```
config/app                                  { registosAbertos: bool, admin: uid }   (criado pela 1.ª conta)
nomes/{nome}                                { uid }                                  (nome de utilizador único)
utilizadores/{uid}                          { nome, criado, admin, bloqueada, perfil{...} }
utilizadores/{uid}/rotinas/{id}             Rotina
utilizadores/{uid}/treinos/{id}             Treino
utilizadores/{uid}/exercicios/{id}          Exercicio (só os próprios)
utilizadores/{uid}/medidas/{id}             Medida
utilizadores/{uid}/definicoes/geral         Definicoes
utilizadores/{uid}/definicoes/notas-ex      { notas: { exId: texto } }  (gravado por chave: notas.<exId>)
utilizadores/{uid}/estado/ativo             Treino em curso
```
- Os documentos têm **a mesma forma JSON da app web** (via `Mapas`), para importar cópias sem conversões.
- Autenticação: o nome de utilizador `ana` vira o email interno `ana@bigorna.app` (nunca mostrado).
- Regras de segurança em `firestore.rules`.
- Sincronização: escuta em tempo real (`addSnapshotListener`) de cada coleção; escritas locais primeiro
  (o Firestore aplica-as logo à cache e envia quando houver rede). Terminar treino = `WriteBatch` atómico.

## Convenções

- Português europeu em todo o texto da UI (strings verbatim das specs). Nomes de código em português como na web.
- Imutabilidade: modelos são `data class`; alterar = `copy()`. Estado da UI em `StateFlow`.
- Nada de lógica de negócio em Composables.
- Sem dependências extra além das do `libs.versions.toml` (gráficos desenhados com `Canvas`).
- Desempenho: `Catalogo` e `Analise` calculados uma vez por `Estado` (não em cada recomposição);
  listas com `LazyColumn` e `key`; `remember`/`derivedStateOf` para derivados.
