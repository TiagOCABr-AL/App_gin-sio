# 02 — Treino em curso, Rotinas, Exercícios (spec funcional para Android)

Fonte: `static/app.js` (linhas 1–530 e secção "ações" 1261–1627), `static/index.html`, `static/biblioteca.js`, `static/estilo.css`, `static/sw.js`.
Idioma da UI: **pt-PT**. Todas as strings abaixo são verbatim (incluindo pontuação, "…" U+2026, "×" U+00D7, "·" U+00B7, "−" U+2212, "•••").

---

## 1. Utilitários

| Função | Comportamento exato | Equivalente Kotlin |
|---|---|---|
| `uid()` | `Date.now().toString(36) + Math.random().toString(36).slice(2, 8)` → base‑36 do epoch ms + até 6 caracteres aleatórios base‑36. Usado para ids de treino, rotina, medida, superset (`'s' + uid()`), e exercício criado (`'c-' + uid()`). | `System.currentTimeMillis().toString(36) + random 6 chars [0-9a-z]` |
| `num(v)` | `''`/`null` → `null`; senão `parseFloat(String(v).replace(',', '.'))` (só a **primeira** vírgula é trocada; `parseFloat` ignora lixo no fim, ex. `"12abc"`→12); não finito → `null`. | aceitar vírgula ou ponto; parse do prefixo numérico |
| `fmtN(n, d=2)` | `null` → `''`; senão arredonda a `d` casas (`Math.round(n*10^d)/10^d`) e formata com `toLocaleString('pt-PT')`: vírgula decimal, sem zeros à direita (máx. 3 casas por defeito do locale, mas o arredondamento prévio limita a `d`), separador de milhares = espaço não‑quebrável **só a partir de 10 000** (pt‑PT tem minimumGroupingDigits = 2; ex. `1234,5` mas `12 345`). | `DecimalFormat` pt-PT com `groupingSize=3`, agrupar só se ≥ 10000 |
| `fmtKg(n)` | `fmtN(n, 1)` e substitui U+00A0 por espaço normal. | |
| `copia(o)` | deep copy via JSON. | `copy()` profunda |
| `fData` | `Intl.DateTimeFormat('pt-PT', {weekday:'short', day:'numeric', month:'short'})` → ex. "seg., 15/12"‑like; em pt‑PT dá "seg., 15 de dez.". | `DateTimeFormatter.ofPattern("EEE, d 'de' MMM", pt-PT)` |
| `fDataAno` | `{day:'numeric', month:'short', year:'numeric'}` → "15 de dez. de 2026" | |
| `fMes` | `{month:'long', year:'numeric'}` → "dezembro de 2026" (o histórico capitaliza a 1.ª letra) | |
| `fHora` | `{hour:'2-digit', minute:'2-digit'}` → "08:05" | |
| `fHoraSeg` | `{hour, minute, second: '2-digit'}` → "08:05:09" | |
| Data "hoje" no ecrã Treinar | `{weekday:'long', day:'numeric', month:'long'}` → "segunda-feira, 15 de dezembro" | |
| `fmtDur(ms)` | `m = max(0, round(ms/60000))`; `m < 60` → `"{m} min"`; senão `"{floor(m/60)} h {MM} min"` (minutos com 2 dígitos). Ex.: `"45 min"`, `"1 h 05 min"`. | |
| `fmtRelogio(ms)` | `s = max(0, floor(ms/1000))`; com horas → `"H:MM:SS"`; sem → `"M:SS"`. Ex.: `"0:07"`, `"12:30"`, `"1:02:03"`. | |
| `fmtDesc(s)` | `0` → `"sem descanso"`; senão `"M:SS"` (ex. 90 → `"1:30"`, 45 → `"0:45"`). | |
| `semana(d)` | timestamp da 00:00 local da segunda‑feira da semana de `d`. | |
| `dtLocal(ms)` | string `yyyy-MM-ddTHH:mm` em hora local (para `datetime-local`). | |
| `primeiroNum(t)` | primeiro número (com `.`/`,` decimal) dentro de um texto; ex. `"8-12"` → 8. | regex `\d+([.,]\d+)?` |
| `topoAlvo(t)` | **maior** número dentro do texto; ex. `"8-12"` → 12, `"10"` → 10. | |
| `aviso(msg)` | toast/snackbar na parte de baixo, visível 3200 ms (um novo substitui o anterior e reinicia o tempo). | `Snackbar` curto (~3,2 s) |
| `esc()` | escape HTML (irrelevante em Compose). | — |

Constantes:

```
DESCANSOS = [0, 30, 45, 60, 75, 90, 120, 150, 180, 240, 300]   // segundos
DEF_BASE  = { descanso: 90, incKg: 2.5, sugestoes: true, som: true, vibrar: true, ecra: true, notif: true, cor: '', tema: 'auto' }
NOME_SERIE = { N: 'Normal', A: 'Aquecimento', F: 'Até à falha', D: 'Drop set' }
```

Persistência: o treino ativo (`S.ativo`) é gravado com debounce de **500 ms** depois de cada mudança (`PUT /api/ativo`), e apagado com `DELETE /api/ativo` ao terminar/descartar. Em Android: guardar localmente (Room/DataStore) com o mesmo debounce, para sobreviver a morte do processo. Erro ao guardar → toast `"Não foi possível guardar: {mensagem}"`.

Ao regressar à app (visibilidade), se não houver gravações pendentes, edição de treino, edição de rotina ou modal aberto, recarrega os dados do servidor e redesenha se `ativo`, nº de treinos, rotinas ou nº de exercícios mudaram (sincronização multi‑dispositivo).

---

## 2. Modelo de exercício

```
Exercicio { id, nome, grupo, equip, tipo, pctCorp (0..1), base?: true (biblioteca), apagado?: true }
```
- Biblioteca: ids `"b-" + slug`, `base: true`, `pctCorp = PCT_CORPORAL[slug] || 0`.
- Criados pelo utilizador: id `"c-" + uid()`; "apagar" é soft delete (`apagado: true`), deixam de aparecer no seletor mas os treinos antigos continuam a resolvê‑los.
- `ex(id)` desconhecido → `{ nome: 'Exercício removido', grupo: '', equip: '', tipo: 'kg' }`.
- `todosEx()` = biblioteca + criados não apagados, ordenado por `nome.localeCompare(.., 'pt')` (Collator pt).

GRUPOS (ordem fixa): `Peito, Costas, Ombros, Bíceps, Tríceps, Antebraço, Quadríceps, Posteriores, Glúteos, Gémeos, Abdominais, Pescoço, Cardio, Corpo inteiro, Outro`
EQUIPAMENTOS: `Halteres, Barra, Kettlebell, Elástico, Peso corporal, Banco, Suspensão, Máquina, Polia, Outro`

### 2.1 Tipos e colunas

| tipo | Rótulo (`TIPOS`) | Colunas (campo → cabeçalho) | Campos opcionais |
|---|---|---|---|
| `kg` | Peso e repetições | `kg`→"kg", `reps`→"Reps" | — |
| `pc` | Peso corporal + carga extra (opcional) | `kg`→"+kg", `reps`→"Reps" | `kg` |
| `reps` | Só repetições | `reps`→"Reps" | — |
| `tempo` | Tempo | `seg`→"Seg" | — |
| `dist` | Distância e tempo | `km`→"km", `min`→"Min" | — |

Tipo desconhecido → colunas de `kg`. Teclado: `reps` e `seg` numérico inteiro; restantes decimal.

### 2.2 PCT_CORPORAL (verbatim, `biblioteca.js`)

```js
// Parte aproximada do peso corporal que cada exercício levanta, para o volume do treino.
// Valores típicos da literatura (ex.: flexões ≈ 65% do peso). Exercícios fora desta lista não contam o peso corporal.
const PCT_CORPORAL = {
  "flexoes": .65, "flexoes-peso": .65, "flexoes-joelhos": .5, "flexoes-inclinadas": .55, "flexoes-declinadas": .7, "flexoes-diamante": .65, "flexoes-diamante-peso": .65, "flexoes-pike": .7,
  "elevacoes": 1, "elevacoes-peso": 1, "elevacoes-supinadas": 1, "elevacoes-supinadas-peso": 1, "elevacoes-atras": 1, "elevacoes-assistidas": .7, "elevacoes-escapulares": 1,
  "fundos-paralelas": 1, "fundos-argolas": 1, "fundos-banco": .7, "remada-invertida": .6, "remada-suspensao": .6,
  "agachamento-livre": .85, "agachamento-salto": .85, "lunge-livre": .85, "pistol-assistido": .85, "sissy-squat": .85, "gemeos-uma-perna": 1,
};
```
(chaves sem o prefixo `b-`.) Exercícios criados escolhem `pctCorp` num seletor: `0` "Não conta", `0.5` "50% do teu peso", `0.65` "65% (como nas flexões)", `0.85` "85% (como no agachamento)", `1` "100% (como nas elevações)".

### 2.3 Volume

- `vol(tipo, s)` (simples, por exercício): `kg|pc` → `(kg||0)*(reps||0)`; restantes 0.
- `volTotal(x, s, peso)` (usado em resumos de treino):
  - só para tipos `kg`, `pc`, `reps` (tempo/dist → 0);
  - `extra = tipo=='reps' ? 0 : (s.kg||0)`;
  - `corp = (x.pctCorp && peso) ? x.pctCorp * peso : 0`;
  - `volume = (extra + corp) * (s.reps||0)`.
- `peso = pesoEm(t.inicio)`: peso corporal da última medida com `peso` cuja `data <= inicio + 24 h`; se nenhuma, o **primeiro** peso registado; se nenhum, `null` (corp=0).
- Séries de aquecimento (`tipo=='A'`) **nunca** contam para volume.
- Resumo ao vivo (`htmlResumo`): volume = soma de `volTotal` das séries **feitas** não‑aquecimento; "séries feitas" = nº de séries feitas (inclui aquecimento); "exercícios" = nº de exercícios. Atualiza a cada tecla nos campos.
- `estatTreino(t)` (treino terminado): `n` = todas as séries, `v` = soma `volTotal` das não‑A.

---

## 3. Recordes (PR)

### 3.1 Valor principal por tipo — `principal(tipo, s)`
- `kg` → `e1rm(s)` (Epley): se `kg` e `reps` não nulos/zero: `reps==1 ? kg : kg * (1 + reps/30)`; senão 0.
- `pc` → `(kg||0)*1000 + (reps||0)` (carga extra domina; desempate por reps).
- `reps` → `reps||0`; `tempo` → `seg||0`; `dist` → `km||0`.

### 3.2 `melhorAntes(exId, tipo, antesDe, semId)`
Máximo de `principal` sobre todas as séries de treinos guardados com `inicio < antesDe` e `id != semId`, deste exercício, com `feito !== false` (séries importadas sem campo `feito` contam) e `tipo != 'A'`. 0 se nenhuma.

### 3.3 `recordes(T)` — séries marcadas com "PR"
Para cada exercício `i` do treino: escolhe a série `idx` com maior `principal` entre as **feitas** não‑A (a primeira em caso de empate). Ignora se não há ou `melhor <= 0`. Só conta se o exercício **já foi feito antes** (existe treino com `inicio < T.inicio`, `id != T.id` que o contenha) **e** `melhor > melhorAntes(...)`. Devolve mapa `i → idx`. Nota: se o mesmo exercício aparece duas vezes no treino, cada ocorrência é avaliada separadamente contra o histórico.
- Na grelha, a célula "Anterior" da série `idx` mostra a etiqueta **"PR"** (fundo dourado `#f2b705`, texto `#1b1916`, fonte mono 10 sp, raio 3).
- No fim: `prs = recordes(final).size` guardado no treino; nº de recordes mostrado.

### 3.4 Recorde ao vivo — `recordeAoVivo(T, e, j)`
Chamado quando a série `j` passa a feita (só no treino em curso, não em edição):
1. série de aquecimento → nada; `v = principal(...)`, `v <= 0` → nada;
2. exercício nunca feito antes → nada;
3. `hoje` = máx de `principal` das outras séries feitas não‑A deste mesmo `exId` em todo o treino atual (excluindo a própria);
4. `antes = melhorAntes(...)`; se `v <= max(antes, hoje)` → nada;
5. resultado: `{ nome, serie: textoSerie(tipo, s), rm: tipo=='kg' ? e1rm(s) : 0, antes: tipo=='kg' ? antes : 0 }`.

Banner (`mostrarRecorde`): topo do ecrã, centrado, largura `min(440dp, ecrã‑24dp)`, fundo `#1b1a18`, texto `#f1ede6`, borda 1 dp + borda esquerda 4 dp **dourada `#f2b705`**, ícone de troféu num círculo dourado. Conteúdo:
- pequeno: **"Novo recorde"**
- negrito: nome do exercício
- linha: `textoSerie` + (se rm) ` · 1RM estimado {fmtKg(round(rm*2)/2)} kg` (arredondado a 0,5 kg; valor em itálico/ênfase) + (se antes>0) ` (antes {fmtKg(round(antes*2)/2)} kg)`.
Animação de entrada de cima (spring overshoot 450 ms), vibração `[60,40,60,40,120]` ms, desaparece aos **5000 ms**. Um novo recorde reinicia a animação e o temporizador.

### 3.5 `textoSerie(tipo, s)` (usado em "Anterior", banner, etc.)
- `kg`: se kg ou reps definidos → `"{fmtKg(kg??0)} kg × {reps??0}"`
- `reps`: `"{reps} reps"`
- `pc`: `"{reps} reps"` + (kg>0 ? ` +{fmtKg(kg)} kg` : '')
- `tempo`: `"{seg} s"`
- `dist`: `"{fmtN(km??0)} km · {fmtN(min??0)} min"`
- vazio → `''` (na coluna "Anterior" mostra `"—"`).

### 3.6 Nota fixa por exercício
- Mapa `NOTAS[exId] → texto` (máx. 500 caracteres), guardado em definições id `notas-ex` (`{id:'notas-ex', notas:{...}}`) com debounce 200 ms.
- Mostrada em cada cartão de exercício do treino (botão com ícone de pionés + texto), por baixo do cabeçalho; tocar abre o editor.
- Editor (modal): título "Nota fixa"; subtítulo `"{nome} · aparece sempre que fizeres este exercício"`; textarea 4 linhas, placeholder "Ex.: banco na posição 4, pega média, cuidado com o ombro esquerdo"; botões: [Apagar] (só se já existe nota; vermelho/perigo, à esquerda) · [Cancelar] · [Guardar]. Guardar texto vazio (trim) = apagar.

---

## 4. Supersets

- Campo `ss` (string ou null) em cada exercício de rotina/treino. **Exercícios consecutivos** com o mesmo `ss` formam um superset.
- `normalizarSS(lista)`: percorre runs consecutivos com o mesmo `ss` original; run de comprimento ≥2 recebe um id **novo** `'s'+uid()`; run de 1 → `ss = null`. Executado após mover/remover/trocar/terminar.
- `letrasSS(lista)`: letras A, B, C… por ordem de primeira aparição (`65 + idx % 26`).
- Cor: `--ss{(letra-'A') % 6}`; paleta (claro / escuro):
  - ss0 `#0f7d78` / `#3cc9c0` (turquesa)
  - ss1 `#6d3fc4` / `#a887f0` (roxo)
  - ss2 `#1d5fd1` / `#6c9ff5` (azul)
  - ss3 `#2f7a2a` / `#6ccb5f` (verde)
  - ss4 `#b0236a` / `#f27ab7` (rosa)
  - ss5 `#8a6400` / `#e0b234` (mostarda)
- Visual: barra esquerda de 3 dp na cor do superset; etiqueta `"Superset {letra}"` (mono 12 sp, na cor) acima do nome.
- `ligadoAoSeguinte(lista, i)` = `lista[i].ss && lista[i+1].ss == lista[i].ss`.
- `alternarSS(lista, i)` (sem efeito se não há seguinte):
  - se ligado ao seguinte → separa: dá a `i+1` e aos que se seguem com o mesmo ss antigo um id novo;
  - senão → liga: `id = lista[i].ss || novo`; o `i+1` e (se `i+1` estava num superset) todo o run seguinte desse superset passam a `id`; `lista[i].ss = id`. Depois `normalizarSS`.
- "Tirar do superset" (treino): `e.ss = null` e normalizar.
- No treino, meta do exercício ligado ao seguinte mostra "Sem descanso: segue para o próximo" em vez de "Descanso M:SS".

---

## 5. Treino em curso

### 5.1 Modelo
```
Treino { id, nome, rotinaId|null, inicio (ms), fim? (ms), notas?, prs?, exercicios: [ExTreino] }
ExTreino { exId, nota: '', ss|null, descanso (s), alvo: {reps: string, kg: number|null}|null, series: [Serie],
           sugKg?: number, semSug?: true, semAq?: true }
Serie { tipo: 'N'|'A'|'F'|'D', feito: bool, kg?, reps?, seg?, km?, min?, rpe?: number, nota?: string }
```

### 5.2 `novoExTreino(exId, alvo?)`
- `prev = ultimo(exId)` = ocorrência desse exercício no treino guardado mais recente (lista ordenada por `inicio` desc) com ≥1 série.
- nº de séries `n = alvo.series || prev.series.length || 3`.
- Série `j`: `tipo = (prev.series[j].tipo == 'A') ? 'A' : 'N'`, `feito=false`, sem valores (os valores aparecem como placeholders).
- `ss = alvo.ss || null`; `descanso = alvo.descanso ?? prev.descanso ?? DEF.descanso (90)`.
- `alvo = alvo ? { reps: alvo.reps || '', kg: alvo.kg ?? null } : null`.

### 5.3 Começar
- `comecar(modelo)`: se já há treino ativo → confirmação "Já tens um treino em curso. Queres descartá-lo e começar outro?" botão perigo **"Descartar e começar"**; se cancelar, nada.
- Novo ativo: `{ id: uid(), nome: modelo.nome || 'Treino', rotinaId: modelo.rotinaId || null, inicio: agora, exercicios: modelo.exercicios.map(novoExTreino) }`. Grava, navega para Treino, scroll ao topo.
- Origens: "Começar treino vazio" (sem exercícios); botão "Começar" de uma rotina (`{nome, rotinaId, exercicios}` — a rotina fornece `series`, `reps`, `kg`, `descanso`, `ss`); "Repetir" um treino do histórico (`series = nº séries`, `descanso`, `ss`, mantém `rotinaId`, sem alvo de reps → alvo `{reps:'',kg:null}`).

### 5.4 Ecrã (treino em curso)
Cabeçalho: chip **"Em curso"** + relógio `fmtRelogio(agora - inicio)` atualizado cada 1 s + botão primário **"Terminar"**. Por baixo, nome do treino editável (textarea 1 linha, a11y "Nome do treino").
Resumo ao vivo: `{volume} kg` "volume" · `{n}` "séries feitas" · `{n}` "exercícios". (A vírgula decimal do volume tem kerning negativo — cosmético.)
Se sem exercícios: "Ainda não há exercícios neste treino."
Cartões de exercício, numerados "01", "02"… (cor de destaque). Rodapé: **"Adicionar exercício"** (primário, largura total) e **"Descartar treino"** (perigo, só em treino em curso, não em edição).
Fora do separador Treino, enquanto há treino ativo, topo de cada ecrã mostra faixa clicável: `Treino em curso: **{nome}**` + relógio → leva ao Treino. Título da janela ganha "● ".

Cartão de exercício:
- (etiqueta "Superset X"), nome (toque → ecrã de detalhe/histórico do exercício), meta: `"Descanso {fmtDesc}"` ou `"Sem descanso: segue para o próximo"`, + se alvo tem reps ou kg: ` · objetivo {reps}` + (kg ? ` a {fmtKg(kg)} kg`).
- Botão "•••" (a11y "Opções do exercício").
- Nota fixa (se existe).
- Textarea "Notas deste treino" (nota do exercício neste treino).
- Dica de sobrecarga progressiva (§5.8) e dica de aquecimento (§5.9).
- Tabela: colunas **Série | Anterior | {colunas do tipo} | ✓**.
  - Série: círculo com rótulo `1,2,3…` para normais (contagem só das `N`), ou a letra `A`/`F`/`D`. A tracejado; F/D texto secundário. Série feita → círculo preenchido cor destaque. a11y: `"Série {j+1}, {NomeSerie}"`. Toque → popup de tipo (§5.6).
  - Anterior: `textoSerie(prev equivalente)` ou "—"; desativado se não há; toque = "usar anterior" (copia os **placeholders** de todos os campos para a série). Mostra "PR" se for a série recorde.
  - Campos: valor atual formatado com `fmtN` ou vazio; placeholder = `placeholder(e,j,campo)` formatado com `fmtN`. Entrada guarda `num(texto)`.
  - ✓ (a11y "Marcar série como feita"); linha feita: fundo dos campos removido, botão preenchido.
  - Linha extra por baixo se a série tem RPE/nota: `"RPE {fmtN(rpe)}"` + `" · "` + nota.
- **"+ Adicionar série"**: nova série `{tipo:'N', feito:false}` que copia os valores não nulos dos campos do tipo da **última** série.
- Teclado: Enter num campo passa o foco ao campo seguinte do ecrã (ImeAction.Next).

### 5.5 Valores "Anterior" e placeholders
`serieAnterior(prev, e, j)` — série equivalente do último treino:
- `eA = e.series[j].tipo == 'A'`; `ord` = nº de séries antes de `j` no treino atual com o mesmo "é aquecimento" que `j`.
- `lista` = séries do `prev` com o mesmo "é aquecimento".
- devolve `lista[ord]`; se não existe e **não** é aquecimento → `lista.last` (última série de trabalho); aquecimento sem par → null.
- `prev = ultimo(exId, antesDe, semId)` com `antesDe = edicao ? edicao.inicio : ∞`, `semId = id do treino atual` (para edição: só treinos anteriores ao editado).

`placeholder(e, j, campo)`, por prioridade:
1. se `e.sugKg` (sugestão aplicada) e série não‑A: `kg` → `sugKg`; `reps` → `primeiroNum(alvo.reps)` (se há alvo);
2. valor do campo na série equivalente anterior, se não nulo;
3. sem alvo → null;
4. `kg` → `alvo.kg`; `reps` ou `seg` → `primeiroNum(alvo.reps)`; outros → null.

### 5.6 Tipo de série e menu da série
Popup ancorado ao círculo (abaixo; acima se não cabe até `altura - 70dp`), fecha ao tocar fora. Itens: `[1] Normal`, `[A] Aquecimento`, `[F] Até à falha`, `[D] Drop set` (o atual destacado), e **"Mais opções…"** → menu modal "Série":
- Normal · Aquecimento · Até à falha · Drop set
- `"Esforço (RPE): {fmtN(rpe)}"` se definido, senão `"Esforço (RPE)…"` → submenu "Esforço (RPE)": "Sem RPE" (remove), 10 "10 · nada mais", 9,5, 9 "9 · mais 1 repetição", 8,5, 8 "8 · mais 2", 7,5, 7 "7 · mais 3", 6,5, 6 "6 · mais 4" (valores com vírgula decimal pt).
- `"Editar nota da série"` se tem nota, senão `"Nota da série…"` → diálogo de texto "Nota da série" (máx. 200; vazio remove).
- "Remover série" (perigo).
- "Cancelar".

### 5.7 Marcar série como feita (`feito`)
Se a série **não** está feita:
1. preenche cada campo nulo com o seu placeholder (se existir);
2. campos obrigatórios ainda nulos (todos menos os de `OPCIONAL`, i.e. `kg` em `pc`) → toast `"Preenche {cab1} e {cab2} antes de marcar"` (cabeçalhos das colunas, ex. "Preenche kg e Reps antes de marcar") e não marca;
3. `feito = true`;
4. (só treino em curso) recorde ao vivo (§3.4);
5. (só treino em curso) se o exercício está ligado ao seguinte (superset) → **não** inicia descanso; faz scroll para o exercício seguinte (primeira linha não feita, centrada);
   senão inicia descanso `e.descanso`; depois, se este exercício é o último de um superset e o primeiro exercício `g` do grupo ainda tem séries por fazer → scroll para `g` (o descanso já começou).
Se já está feita → desmarca (`feito=false`), sem outras ações.
Também desbloqueia o áudio (necessário para o bip).

### 5.8 Sobrecarga progressiva — `sugestao(e)`
Condições (todas): não é edição; `e.alvo` existe; `DEF.sugestoes`; `topo = topoAlvo(alvo.reps)` não nulo; tipo ∈ {kg, pc, reps, tempo}. `campo = tempo ? 'seg' : 'reps'`.
- `sess` = as **2 sessões mais recentes** (treinos guardados, excluindo o atual) que têm séries não‑A desse exercício (todas as ocorrências do exercício nesse treino juntas).
- Exige 2 sessões e que **todas** as séries não‑A de ambas tenham `campo >= topo`.
- `kgs = [max kg sessão1, max kg sessão2]` (nulo=0); exige `kgs[0] == kgs[1]`.
- Texto (`un` = `"{topo} s"` em tempo, senão `"{topo} repetições"`):
  - `kg`, ou `pc` com `kgs[0] > 0`: `novo = round2(kgs[0] + DEF.incKg)` (incKg defeito 2,5) → **"Fizeste {un} em todas as séries nas últimas 2 vezes com {fmtKg(kg)} kg. Sobe para {fmtKg(novo)} kg."** + botão **"Aplicar"** (define `sugKg = novo`).
  - tempo: **"Aguentaste {un} em todas as séries nas últimas 2 vezes. Tenta {topo+5} s."**
  - restantes (reps ou pc sem carga): **"Fizeste {un} em todas as séries nas últimas 2 vezes. Tenta {topo+1} por série."** — se tipo `reps` e existe exercício com id `{exId}-peso` (ex. `b-flexoes` → `b-flexoes-peso`), antes do ponto acrescenta **", ou passa para a versão com peso"**.
- Depois de aplicada: texto **"Sugestão aplicada: {fmtKg(sugKg)} kg."** sem botão Aplicar (placeholders passam a usar sugKg e primeiro número do alvo).
- Botão "×" (a11y "Dispensar") → `semSug = true` (oculta neste treino).
- Visual `.dica`: barra esquerda 3 dp cor destaque, fundo destaque‑fraco.

### 5.9 Aquecimento sugerido — `aquecimento(e)`
Mostra se: não dispensado (`!semAq`), nenhuma série é `A`, nenhuma série feita, não é edição, e:
- tipo `kg`; `j` = primeira série não‑A; `base = series[j].kg ?? placeholder(e,j,'kg')`; `base >= 20` kg.
- `passo = base >= 40 ? 2.5 : 1`; `arr(v) = max(passo, round(v/passo)*passo)`.
- séries: `50% × 8`, `70% × 5`, `85% × 3` (kg = `arr(base*f)`), tipo `A`, não feitas.
Texto: **"Aquecimento sugerido: {kg} kg × 8 · {kg} kg × 5 · {kg} kg × 3"**; botões **"Adicionar"** (insere as 3 séries no **início**) e "×" (`semAq = true`).
Ex.: base 60 → 30×8, 42,5×5, 50×3. Base 25 → 13×8 (12,5→round=13? `round(12.5/1)=13`), 18×5 (17,5→18), 21×3 (21,25→21).

### 5.10 Menu "•••" do exercício (título = nome do exercício)
Opções, por esta ordem:
1. `"Tempo de descanso: {fmtDesc}"` → menu "Descanso" com DESCANSOS (0 → "Sem descanso", outros M:SS).
2. (se há seguinte) "Separar do exercício seguinte" / "Fazer superset com o seguinte".
3. (se em superset) "Tirar do superset".
4. "Editar nota fixa" / "Adicionar nota fixa".
5. "Ver histórico e progresso" (→ ecrã do exercício).
6. "Subir" · 7. "Descer" (sem efeito nos extremos; aparecem sempre).
8. "Trocar exercício" → seletor de escolha única; novo `novoExTreino(id)` com as **mesmas tipos de série** (sem valores, não feitas) e o mesmo `ss`; perde notas/valores.
9. "Remover exercício" (perigo, **sem confirmação**).
10. "Cancelar".
Após mudanças estruturais: `normalizarSS`, gravar, redesenhar.

### 5.11 Adicionar exercícios
"Adicionar exercício" → seletor múltiplo; cada id escolhido (pela ordem de seleção) é acrescentado ao fim com `novoExTreino(id)` (sem alvo).

### 5.12 Temporizador de descanso
- Duração por exercício (`e.descanso`), escolhida via rotina, último treino ou `DEF.descanso` (90 s, configurável em Definições). 0 = sem descanso (não inicia).
- Início (`iniciarDescanso`): pede permissão de notificações se `DEF.notif` e ainda não decidido; `fim = agora + seg`; `total = seg`; tick a cada 250 ms.
- Barra inferior fixa (acima da navegação; fundo `#1b1a18`, texto `#f1ede6`): barra de progresso fina (3 dp, cor destaque) no topo com largura `falta/total`; texto mono 22 sp **"Descanso {fmtRelogio(falta + 999)}"** (arredonda para cima); botões **"−15"**, **"+15"**, **"Saltar"**.
  - ±15: `fim += ±15 s`, `total = max(total ± 15, 1)`.
  - Saltar: para, esconde, fecha notificação.
- Fim: bip (se `DEF.som`: 3 bips 880 Hz, ganho 0,25, 180 ms cada, aos 0/0,35/0,7 s) + vibração `[300,150,300]` se `DEF.vibrar`; notificação de fim; esconde barra; toast **"Descanso terminado"**.
- Iniciar outro descanso substitui o atual.
- Notificação contínua (só com app em segundo plano, `DEF.notif`, permissão concedida): tag `descanso`, título `"Descanso {M:SS}"` (atualizada ≥1 s), corpo `"Termina às {HH:mm:ss}"` + (se há) `"\nA seguir: {próxima}"`, silenciosa, persistente, ações **"+15 s"** (soma 15 s ao fim e ao total) e **"Saltar"**; toque abre o Treino. Ao voltar à app fecha‑se.
  - Android: usar foreground service / notificação com `setUsesChronometer(true)` + `setChronometerCountDown(true)` e `AlarmManager` exato para o fim.
- Notificação de fim (só em segundo plano): título **"Descanso terminado"**, corpo `"A seguir: {próxima}"` ou **"Bora para a próxima série."**, com som e vibração `[300,150,300]`.
- `proximaSerie()`: primeiro exercício com série não feita `j` → `"{nome}, aquecimento"` se A, senão `"{nome}, série {n}"` onde `n` = nº de séries não‑A até `j` inclusive.

### 5.13 Manter ecrã ligado
Enquanto há treino ativo e `DEF.ecra` (defeito true) e app visível → wake lock de ecrã; liberta quando não há treino ou opção desligada. Android: `FLAG_KEEP_SCREEN_ON` / `Modifier.keepScreenOn` no ecrã enquanto `ativo != null && def.ecra`.

### 5.14 Descartar
Confirmação "Descartar este treino? O que registaste perde-se." botão perigo **"Descartar"** → apaga ativo, para descanso, cancela gravação pendente, `DELETE ativo`.

### 5.15 Terminar
1. `preenchida(s)` = não feita e algum de `kg/reps/seg/km/min` não nulo. Conta `nPreench` e `nFeitas`.
2. Se `nFeitas == 0` → menu **"Não marcaste nenhuma série"**:
   - (se nPreench) "Marcar a série preenchida como feita e guardar" / "Marcar as {n} séries preenchidas como feitas e guardar" (`marcar`)
   - "Guardar só a duração, sem séries" (`vazio`)
   - "Descartar o treino" (perigo → fluxo descartar com confirmação)
   - Cancelar → volta.
3. `construir(marcar)`: cópia; se marcar, séries preenchidas recebem placeholders nos campos nulos e `feito=true`; se `vazio` → `exercicios = []`; senão mantém só séries feitas e remove exercícios sem séries; `normalizarSS`; `fim = agora`.
4. Diálogo **"Terminar treino"**: números `{fmtDur}` "duração", `{fmtKg(v)}` "kg de volume", `{n}` "séries", e (se há) `{k}` "recorde"/"recordes" (cor dourada‑texto). Se recordes: `"Recordes: {nomes separados por ', '}."`.
   - se `vazio`: "O treino fica no histórico com a duração e as notas, sem séries."
   - senão se há feitas e preenchidas: checkbox "Guardar também a série preenchida que não marcaste" / "Guardar também as {n} séries preenchidas que não marcaste" (desmarcada).
   - senão se há séries não feitas: "As séries não marcadas não são guardadas."
   - "Notas do treino" (textarea 2 linhas, placeholder "Como correu?").
   - Se veio de rotina e (não vazio) e a estrutura mudou (compara lista `[exId, nº séries, tem ss]` da rotina vs final): checkbox `Atualizar a rotina "{nome}" com estes exercícios e séries` (desmarcada).
   - Botões **"Continuar a treinar"** (fecha, nada muda) · **"Guardar treino"** (primário).
5. Guardar: se checkbox de preenchidas → reconstrói com marcar; `notas`, `prs = recordes(final).size`; remove `alvo` de cada exercício (sugKg/semSug/semAq ficam); grava treino; insere no histórico (ordenado por início desc).
   - Atualizar rotina: cada exercício final → `{ exId, series: nº séries não‑A (ou total se 0), reps: reps antigo da rotina para esse exId ?? String(última série .reps ?? .seg ?? ''), kg: kg antigo ?? null, descanso: e.descanso, ss }`.
   - Limpa ativo, para descanso, `DELETE ativo`; toast `"Treino guardado, com {k} recorde!"`/`"… {k} recordes!"` ou **"Treino guardado"**; navega para o detalhe do treino.

### 5.16 Edição de treino passado (mesmo editor)
Entrar por "Editar" no histórico: cópia do treino; séries sem `feito` ficam `feito=true`. Cabeçalho: nome editável (a11y "Nome do treino"), **"Cancelar"**, **"Guardar"**; campos "Início" (data‑hora) e "Duração (min)" (mudar início mantém duração; duração redefine `fim`). Sem relógio, sem sugestões, sem aquecimento, sem descanso, sem recorde ao vivo, sem "Descartar treino". "Anterior" usa treinos antes do início editado. Guardar: só séries feitas; se nenhuma → toast "O treino tem de ter pelo menos uma série feita"; recalcula `prs`; toast "Alterações guardadas"; volta. Sair do separador Treino descarta a edição.

---

## 6. Rotinas

### 6.1 Modelo
```
Rotina { id, nome (≤60), notas, ordem: int, exercicios: [ { exId, series (1..20), reps: string (ex. "8-12"), kg: number|null, descanso: s, ss|null } ] }
```
Ordenação: `ordem` asc (null=0), depois `nome.localeCompare`. `proximaOrdem = max(-1, ordens) + 1`.

### 6.2 Lista (separador "Rotinas")
- Título "Rotinas"; subtítulo `"{n} rotina"`/`"{n} rotinas"` + ", sem limite"; em modo ordenar: "Arrasta pela pega ou usa as setas".
- Botões do topo: normal → "Ordenar" (só se ≥2 rotinas) + **"Nova rotina"**; a ordenar → **"Concluído"**. Com <2 rotinas o modo ordenar desliga‑se. Sair do separador desliga‑o.
- Linha de rotina (`cartaoRotina`): nome (negrito) + meta: `"{n} exercício|exercícios"` + `" · "` + até 3 grupos musculares distintos (ordem de aparição) separados por ", " + "…" se >3; sem exercícios → "Sem exercícios". À direita: botão **"•••"** (a11y "Opções da rotina") e botão primário **"Começar"**.
- Menu "•••" (título = nome da rotina): "Editar" → editor; "Mudar a ordem" → ativa modo ordenar; "Cancelar".
- Modo ordenar: linha com pega (6 pontos) à esquerda, nome, setas "↑" (a11y "Subir", desativada na 1.ª) e "↓" (a11y "Descer", desativada na última). Setas trocam com a vizinha e gravam. Arrastar pela pega: reordena ao vivo (insere antes da primeira linha cujo centro está abaixo do dedo), auto‑scroll perto das margens (top < 80 dp, bottom > altura‑120 dp, 8 px por evento); ao largar, se mudou, grava `ordem = índice` em cada rotina alterada (erro → "Não consegui guardar a ordem"). Android: `LazyColumn` com reorder por long‑press/drag handle.
- Sem rotinas (`semRotinas`), também no ecrã Treinar: cartão "Ainda não tens rotinas. Uma rotina é um plano de treino que repetes, por exemplo "Pernas" ou "Superior"." + **"Criar rotina"** + **"Usar 4 rotinas de exemplo"**.
- Exemplos: cria as 4 `ROTINAS_EXEMPLO` (Corpo inteiro A, Corpo inteiro B, Superior, Inferior) com `notas = 'Rotina de exemplo: ajusta à tua vontade.'`, `ordem = nºexistentes + k`, `kg null`, `descanso 90`; toast "Rotinas de exemplo criadas".

### 6.3 Ecrã Treinar (sem treino ativo)
"Treinar"; `"{data longa} · 1 treino esta semana"` / `"{n} treinos esta semana"` (desde segunda 00:00); **"Começar treino vazio"**; secção "As minhas rotinas" + "Gerir" (→ Rotinas); lista de rotinas (como acima) ou `semRotinas`; secção "Último treino" + "Ver todos" + cartão do último treino.

### 6.4 Editor de rotina (`#rotina/{id}` ou `#rotina/nova`)
- Título "Nova rotina" / "Editar rotina"; botões **"Cancelar"** (descarta, volta) e **"Guardar"**.
- "Nome" (placeholder "Ex.: Pernas e glúteos", máx. 60), "Notas" (placeholder "Opcional").
- Secção "Exercícios". Por exercício: (etiqueta Superset), nome, grupo; "↑" "↓" (a11y Subir/Descer, desativadas nos extremos), "×" perigo (a11y "Remover", sem confirmação); se não é o último: botão "Separar do seguinte" / "+ Superset com o seguinte".
  - Campos: "Séries" (int, clamp 1..20, inválido→1; defeito 3), "Reps" ou "Segundos" (se tipo tempo; texto livre, placeholder "8-12"), "kg" (tipo kg) ou "+kg" (tipo pc) — decimal, nulo se vazio; "Descanso" (seletor DESCANSOS; 0 → "nenhum"; defeito selecionado 90).
  - Sem exercícios: "Sem exercícios."
- **"Adicionar exercícios"** → seletor múltiplo; cada um entra com `{series:3, reps: tempo?'30':'10', kg:null, descanso: DEF.descanso}`.
- Só ao editar existente: **"Duplicar rotina"** (cria cópia imediatamente gravada com nome `"{nome} (cópia)"`, novo id, `ordem` no fim, e abre o editor da cópia — inclui alterações não guardadas da original), **"Apagar rotina"** (confirmação `Apagar a rotina "{nome}"? Os treinos já feitos ficam no histórico.` botão "Apagar").
- Guardar: nome trim vazio → toast "Dá um nome à rotina"; grava; toast "Rotina guardada"; volta.
- Mover/remover → `normalizarSS`.
- Do histórico, "guardar como rotina" (`paraRotina`): nova rotina com nome do treino, `series` = nº séries não‑A (ou total), `reps = String(última série .reps ?? .seg ?? '')`, `kg = última série .kg ?? null`, `descanso ?? 90`, `ss`; abre o editor.

---

## 7. Modais, menus e botão voltar

- Um modal de cada vez (fila: o seguinte espera que o anterior feche). Abrir um modal empilha uma entrada no histórico; o **voltar** do sistema fecha o modal (resultado `null` = cancelado). Fechar por botão também consome essa entrada. Tocar fora (scrim) ou Esc → cancelar. Bloqueia scroll do fundo. Foco no primeiro campo/botão.
- Android: `Dialog`/`ModalBottomSheet` + `BackHandler` → resultado null.
- `confirmar(texto, sim='Confirmar', perigo=true)`: texto 17 sp, botões "Cancelar" + `sim` (vermelho se perigo, senão primário).
- `pedirTexto(titulo, valor)`: campo (máx. 200), "Cancelar"/"Guardar"; Enter = Guardar; devolve trim.
- `opcoes(titulo, lista)`: lista vertical de botões (alguns "perigo") + "Cancelar" no fim.
- Popup de tipo de série: não é modal (fecha ao tocar fora).
- Navegação: Rotinas é a base da pilha; outras secções ficam por cima, por isso "voltar" numa secção principal leva a Rotinas; ecrãs de detalhe voltam ao ecrã de origem. Ao sair do editor de rotina (`#rotina`) o rascunho é descartado. Deslizar horizontalmente muda entre secções principais (Treino, Rotinas, Histórico, Progresso, Exercícios), exceto sobre campos/tabela de séries/lista a ordenar. Ver spec de navegação.
- Teclado: campos focados fazem scroll para ficar centrados se ficariam tapados (margem de 70 dp para barra de descanso/navegação).

### 7.1 Seletor de exercícios (`escolherEx(varios)`)
- Ecrã/folha a ecrã inteiro: botão "Fechar" (→ null), título **"Escolher exercício"**, pesquisa (placeholder "Procurar"), dois seletores: "Músculos" (= todos) + GRUPOS; "Equipamento" (= todos) + EQUIPAMENTOS; botão **"+ Criar exercício novo"**; lista.
- Filtro: grupo igual, equip igual, nome contém a pesquisa — ambos em minúsculas e **sem acentos** (NFD, remove marcas).
- Ordem: por frequência de uso nos **60 treinos mais recentes** (nº de treinos/ocorrências do exId, desc), estável sobre a ordem alfabética pt.
- Item: bolinha com as 2 primeiras letras do grupo, nome, subtítulo `"{grupo} · {equip}"` + (não base) `" · criado por ti"`. Vazio: "Nenhum exercício encontrado".
- Múltiplo: tocar alterna seleção (fundo destaque‑fraco, bolinha cheia) e mostra à direita o número de ordem (1,2,…); botão fixo em baixo **"Adicionar"** (desativado com 0) ou **"Adicionar {n} exercícios"** (n>1). Devolve ids pela ordem de seleção.
- Único (trocar): tocar devolve logo `[id]`; botão inferior escondido.
- "+ Criar exercício novo" → fecha o seletor e abre `formEx()`; no modo único, o exercício criado é devolvido; no múltiplo (ou se cancelar), reabre o seletor (seleção anterior perdida).

### 7.2 Formulário de exercício (`formEx`)
Título "Novo exercício"/"Editar exercício"; "Nome" (máx. 80), "Músculo principal" (defeito Peito), "Equipamento" (defeito Halteres), "Peso corporal no volume" (§2.2, defeito 0), "O que registas" (TIPOS, defeito kg); "Cancelar"/"Guardar". Nome vazio → toast "Dá um nome ao exercício". Grava `PUT exercicios/{id}`.

---

## 8. Definições relevantes (consumidas aqui)
`descanso` (s, defeito 90), `incKg` (2,5), `sugestoes` (true), `som` (true), `vibrar` (true), `ecra` (true), `notif` (true). Cor de destaque configurável (defeito laranja `#c63f0b` claro / `#ff6a2b` escuro); dourado de recordes fixo `#f2b705` (texto dourado `#8a6400` claro / `#f2b705` escuro).

---

## 9. Strings (pt-PT, verbatim) por ecrã

### Navegação / global
- Treino · Rotinas · Histórico · Progresso · Exercícios · BIGorna · A carregar…
- Treino em curso: {nome}  (faixa)
- Não foi possível guardar: {msg}
- Exercício removido
- Sem ligação ao servidor · Confirma que o portátil está ligado e que estás na rede de casa. · Tentar outra vez

### Treinar (sem treino ativo)
- Treinar
- {data} · 1 treino esta semana / {data} · {n} treinos esta semana
- Começar treino vazio
- As minhas rotinas · Gerir
- Último treino · Ver todos
- Ainda não tens rotinas. Uma rotina é um plano de treino que repetes, por exemplo "Pernas" ou "Superior".
- Criar rotina · Usar 4 rotinas de exemplo
- Rotinas de exemplo criadas · Rotina de exemplo: ajusta à tua vontade.

### Treino em curso
- Em curso · Terminar · Nome do treino (a11y)
- volume · séries feitas · exercícios · kg
- Ainda não há exercícios neste treino.
- Adicionar exercício · Descartar treino
- Descanso {M:SS} · sem descanso · Sem descanso: segue para o próximo
- · objetivo {reps} · a {kg} kg
- Opções do exercício (a11y) · Notas deste treino
- Série · Anterior · kg · +kg · Reps · Seg · km · Min
- Série {n}, {tipo} (a11y) · Marcar série como feita (a11y) · — · PR
- + Adicionar série
- RPE {v}
- Preenche {campos} antes de marcar  (campos unidos por " e ")
- Já tens um treino em curso. Queres descartá-lo e começar outro? · Descartar e começar
- Treino (nome por defeito)

### Dicas
- Fizeste {topo} repetições em todas as séries nas últimas 2 vezes com {kg} kg. Sobe para {novo} kg.
- Aguentaste {topo} s em todas as séries nas últimas 2 vezes. Tenta {topo+5} s.
- Fizeste {topo} repetições em todas as séries nas últimas 2 vezes. Tenta {topo+1} por série.
- , ou passa para a versão com peso
- Sugestão aplicada: {kg} kg.
- Aplicar · × · Dispensar (a11y)
- Aquecimento sugerido: {kg} kg × {reps} · … · Adicionar

### Tipo de série / menu série
- Normal · Aquecimento · Até à falha · Drop set · Mais opções…
- Série · Esforço (RPE): {v} · Esforço (RPE)… · Editar nota da série · Nota da série… · Remover série · Cancelar
- Esforço (RPE) · Sem RPE · 10 · nada mais · 9,5 · 9 · mais 1 repetição · 8,5 · 8 · mais 2 · 7,5 · 7 · mais 3 · 6,5 · 6 · mais 4
- Nota da série · Guardar

### Menu exercício
- Tempo de descanso: {fmtDesc} · Separar do exercício seguinte · Fazer superset com o seguinte · Tirar do superset
- Editar nota fixa · Adicionar nota fixa · Ver histórico e progresso · Subir · Descer · Trocar exercício · Remover exercício
- Descanso (título) · Sem descanso · 0:30 0:45 1:00 1:15 1:30 2:00 2:30 3:00 4:00 5:00
- Superset {letra}

### Nota fixa
- Nota fixa · {nome} · aparece sempre que fizeres este exercício
- Ex.: banco na posição 4, pega média, cuidado com o ombro esquerdo
- Apagar · Cancelar · Guardar

### Recorde
- Novo recorde · {série} · 1RM estimado {kg} kg · (antes {kg} kg)
- {kg} kg × {reps} · {reps} reps · +{kg} kg · {seg} s · {km} km · {min} min

### Descanso
- Descanso {M:SS} · −15 · +15 · Saltar · Descanso terminado
- Notificação: Descanso {M:SS} · Termina às {HH:mm:ss} · A seguir: {próxima} · +15 s · Saltar
- Notificação fim: Descanso terminado · A seguir: {próxima} · Bora para a próxima série.
- {nome}, aquecimento · {nome}, série {n}

### Descartar / Terminar
- Descartar este treino? O que registaste perde-se. · Descartar
- Não marcaste nenhuma série
- Marcar a série preenchida como feita e guardar · Marcar as {n} séries preenchidas como feitas e guardar
- Guardar só a duração, sem séries · Descartar o treino
- Terminar treino · duração · kg de volume · séries · recorde · recordes · Recordes: {lista}.
- O treino fica no histórico com a duração e as notas, sem séries.
- Guardar também a série preenchida que não marcaste · Guardar também as {n} séries preenchidas que não marcaste
- As séries não marcadas não são guardadas.
- Notas do treino · Como correu?
- Atualizar a rotina "{nome}" com estes exercícios e séries
- Continuar a treinar · Guardar treino
- Treino guardado · Treino guardado, com {n} recorde! · Treino guardado, com {n} recordes!
- {m} min · {h} h {mm} min

### Edição de treino passado
- Cancelar · Guardar · Início · Duração (min)
- O treino tem de ter pelo menos uma série feita · Alterações guardadas

### Rotinas (lista)
- Rotinas · {n} rotina, sem limite / {n} rotinas, sem limite · Arrasta pela pega ou usa as setas
- Ordenar · Nova rotina · Concluído
- {n} exercício / {n} exercícios · Sem exercícios
- Opções da rotina (a11y) · ••• · Começar
- Editar · Mudar a ordem · Cancelar
- ↑ Subir (a11y) · ↓ Descer (a11y)
- Não consegui guardar a ordem

### Editor de rotina
- Nova rotina · Editar rotina · Cancelar · Guardar
- Nome · Ex.: Pernas e glúteos · Notas · Opcional
- Exercícios · Sem exercícios.
- Separar do seguinte · + Superset com o seguinte · × Remover (a11y)
- Séries · Reps · Segundos · kg · +kg · Descanso · nenhum · 8-12
- Adicionar exercícios · Duplicar rotina · Apagar rotina
- {nome} (cópia)
- Apagar a rotina "{nome}"? Os treinos já feitos ficam no histórico. · Apagar
- Dá um nome à rotina · Rotina guardada

### Seletor de exercício
- Fechar · Escolher exercício · Procurar · Músculos · Equipamento · + Criar exercício novo
- {grupo} · {equip} · criado por ti
- Nenhum exercício encontrado
- Adicionar · Adicionar {n} exercícios

### Formulário de exercício
- Novo exercício · Editar exercício · Nome · Músculo principal · Equipamento · Peso corporal no volume · O que registas
- Não conta · 50% do teu peso · 65% (como nas flexões) · 85% (como no agachamento) · 100% (como nas elevações)
- Peso e repetições · Peso corporal + carga extra (opcional) · Só repetições · Tempo · Distância e tempo
- Dá um nome ao exercício · Cancelar · Guardar
- (grupos e equipamentos listados em §2)

### Diálogos genéricos
- Confirmar · Cancelar · Guardar

---

## 10. Notas / particularidades a preservar
- `num()` só troca a primeira vírgula; campos aceitam "12,5".
- Placeholders não são valores: só passam a valores ao marcar a série, ao tocar em "Anterior" ou ao terminar com "marcar preenchidas".
- "Anterior" para séries de trabalho além das do treino anterior repete a **última** série de trabalho anterior; aquecimentos extra ficam "—".
- Recordes não contam na primeira vez que se faz um exercício.
- Recorde `pc`: carga extra pesa ×1000 face às reps.
- "Remover exercício", "Remover série" e "×" na rotina não pedem confirmação.
- Ao terminar, `alvo` é removido; `sugKg`, `semSug`, `semAq` ficam no treino guardado (inofensivo).
- Rotina guarda `series` como número; a comparação "mudou rotina" usa `+e.series`.
