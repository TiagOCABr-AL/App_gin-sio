# BIGorna Android — arquitetura

App Android nativa (Kotlin + Jetpack Compose + Material 3) que substitui a app web BIGorna.
Os dados vivem no **servidor de casa** (o mesmo da app web, acessível pelo Tailscale ou na rede de
casa) e numa **cópia local** no telemóvel: a app funciona sem rede e sincroniza em tempo real entre dispositivos.
As contas são as do servidor (nome de utilizador + palavra-passe, sessão por token). Protocolo: `docs/PROTOCOLO.md`.

Especificações de origem (extraídas da app web, verbatim): `docs/spec/01-dados-servidor.md`,
`02-treino-rotinas.md`, `03-outros-ecras.md`, `04-design.md`. **São a fonte de verdade do comportamento.**

## Módulos

| módulo | o quê | depende de |
|---|---|---|
| `:core` | Kotlin puro (JVM, sem Android), por cima da lógica em Rust (ver a seguir): modelos, biblioteca de exercícios, regras (volume, recordes, supersets, treino em curso, sobrecarga, aquecimento), estatísticas, importação Hevy, CSV, cópias JSON, **sincronização com o servidor** (`sync/`). Testado com JUnit 5 (`./gradlew :core:test`). | coroutines, serialization |
| `:app` | Android: contentor (liga o `sync/` ao Android), serviços (descanso, notificações, Tailscale), ViewModels, UI Compose. | `:core`, AndroidX, Compose |

Regra: **toda a lógica que não precisa de Android vive no `:core`** e tem testes. A UI só desenha e chama funções.

## Lógica em Rust

As contas e as regras estão em `../rust/nucleo` (sem ecrãs, rede nem relógio próprios). O Kotlin do `:core` mantém as
mesmas classes e funções, mas chama o Rust por `core/nativo`: uma só função nativa (`Nativo.chamar`), com um número de
operação e os argumentos num formato binário simples (`Codec.kt` ↔ `codec.rs`/`modelo.rs`; operações em
`rust/android/src/ops.rs`). O que é caro de construir (histórico analisado, catálogo, dados da conta) fica do lado do Rust
e o Kotlin guarda só uma `Alca`. Em Kotlin ficam os modelos, a rede, as contas, os tempos e as mudanças simples de um campo.

- Testes: `./gradlew :core:test` compila o Rust para o computador (precisa de `cargo`).
- Telemóvel: bibliotecas já compiladas em `app/src/main/jniLibs`. Depois de mudar o Rust: `rust/compilar-android.sh`.

## Pacotes

```
core/src/main/kotlin/pt/bigorna/core/
  modelo/Modelos.kt          modelos @Serializable (nomes de campos = app web)       [feito]
  dados/Repositorio.kt       interfaces Repositorio, Contas, Pacote, Sessao          [feito]
  dados/Formato.kt           JsonBigorna, Mapas (doc <-> Map)                         [feito]
  sync/                      cliente do servidor de casa (ver "Sincronização" abaixo)  [feito]
  util/                      Ids, Num (ler/formatar pt-PT), Datas (formatos pt-PT, durações), Constantes,
                             PaletaDestaque (cores a partir do destaque; iguais às de static/cores.js, ver testes/cores.json)
  biblioteca/                Biblioteca (126 exercícios, grupos, equipamentos, PCT_CORPORAL, rotinas de exemplo),
                             Catalogo (resolução de ids), TiposEx (colunas/cabeçalhos por tipo)
  regras/                    Analise (índices do histórico, volume, pesoEm, recordes), TextoSerie,
                             Supersets, TreinoEmCurso (começar, anterior, placeholders, marcar, sugestão,
                             aquecimento, terminar), Rotinas (ordem, atualizar a partir de treino),
                             Feed (menu Treinos: juntar os meus aos das outras contas, cartões)
  estatisticas/              Progresso (números, semana, calendário, 12 semanas, séries por músculo,
                             por exercício, séries do gráfico), Medidas
  io/                        HevyCsv (importar), HevyNomes (tabela de 87 nomes), Csv (exportar treinos e
                             medidas), Copias (ler treinos-v1 / treinos-v2, escrever treinos-v1)

app/src/main/java/pt/bigorna/app/
  BigornaApp.kt              Application: contentor + ciclo de vida (primeiro plano ↔ ligação ao vivo)
  MainActivity.kt            edge-to-edge, splash, tema, raiz da UI
  dados/Contentor.kt         injeção manual: ContasServidor + RepositorioSync (ficheiros em filesDir/bigorna)
  servico/                   Descanso (temporizador + notificação + alarme), Avisos (som, vibração),
                             Tailscale (ligar a VPN: ação com.tailscale.ipn.CONNECT_VPN)
  ui/tema/                   cores claro/escuro + cor de destaque, tipografia (fontes), formas, grão e veios do fundo
  ui/comp/                   componentes partilhados (botões, cabeçalho com barra, folhas/diálogos, campos,
                             menus •••, aviso/toast, gráfico de linhas, gráfico de barras, ícones)
  ui/nav/                    Navegacao (rotas + pilha "Rotinas é a base"), Raiz (barra de baixo, deslizar
                             entre secções, faixa "treino em curso", barra de descanso, aviso de recorde)
  ui/treino/                 treino em curso / edição de treino passado (ecrã de detalhe), terminar
  ui/treinos/                menu Treinos: os treinos de todas as contas que partilham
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

## Sincronização com o servidor de casa (`core/sync/`)

Protocolo completo em `docs/PROTOCOLO.md` (documentos JSON com a forma da app web, *last-write-wins* por `ts`,
tombstones, cursor `seq` por utilizador, `POST /api/sync`, eventos `GET /api/eventos`).

| peça | o quê |
|---|---|
| `Transporte` / `HttpTransporte` | JSON sobre `HttpURLConnection` (Bearer, tempos limite, `{"erro"}` → exceção pt-PT; sem rede → "Sem ligação ao servidor"; 401 → `SessaoExpirada`) e leitor SSE cancelável (tempo de leitura 60 s > ping de 25 s). |
| `ContasServidor : Contas` | entrar/registar com `"cliente":"android"` → token; sessão guardada (`sessao.json`) para abrir sem rede; 401 → ecrã de entrada com "Sessão expirada" (dados e fila ficam); sair → envia pendentes, `POST /api/sair`, apaga dados locais; entrar noutra conta apaga os dados da anterior. |
| `RepositorioSync : Repositorio` | sessão, rede e tempos; os dados, a fila e as regras estão no `Motor` (Rust, `rust/nucleo/src/sinc`). Local primeiro: estado = base confirmada ⊕ fila de envio (uma entrada por documento, a mais recente). Envia/recebe em blocos de ≤ 2000; `confirmadas` (ou o eco) confirma, `rejeitadas` recusa. Treino em curso: o 1.º toque segue logo e os seguintes juntam-se, um envio a cada 100 ms; terminar = treino + apagar ativo (+ rotina) com o mesmo `ts`. Notas fixas: só as chaves alteradas, juntas à versão do servidor. Ao vivo em primeiro plano (SSE com os documentos: aplica sem mais pedidos; espera 1 s → 30 s; sem rede liga o Tailscale no máx. 1×/min e tenta logo de novo). |
| `ArmazemFicheiros` | `base.jsonl` (compactada de vez em quando) + `diario.jsonl` (acrescentos baratos a cada sincronização) + `pendentes.json`; escrita atómica (temporário + fsync + mudança de nome); gravações agrupadas (300 ms) e imediatas ao ir para segundo plano. |

Garantias: nenhuma alteração local se perde (fila em disco antes de qualquer envio; a ordem das gravações tolera
cortes de energia); um documento remoto nunca substitui uma edição local mais recente; um treino terminado nunca
ressuscita; dados estranhos do servidor nunca rebentam a app (documentos inválidos são ignorados campo a campo).

Ligação: `res/xml/rede.xml` permite HTTP simples (rede de casa `http://192.168.1.122`; IP do tailnet, já cifrado
pelo WireGuard). O manifesto declara `<queries>` para o pacote `com.tailscale.ipn`.

## Convenções

- Português europeu em todo o texto da UI (strings verbatim das specs). Nomes de código em português como na web.
- Imutabilidade: modelos são `data class`; alterar = `copy()`. Estado da UI em `StateFlow`.
- Nada de lógica de negócio em Composables.
- Sem dependências extra além das do `libs.versions.toml` (gráficos desenhados com `Canvas`).
- Desempenho: `Catalogo` e `Analise` calculados uma vez por `Estado` (não em cada recomposição);
  listas com `LazyColumn` e `key`; `remember`/`derivedStateOf` para derivados.
