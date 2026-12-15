# 01 — Dados e servidor (BIGorna)

Especificação extraída de `server.py`, `copia.py`, `static/app.js`, `static/biblioteca.js` e `static/entrar.html`
(commit `ee35817`). Objetivo: reescrever o cliente como app Android nativa (Kotlin, Compose, Room) com
sincronização imediata, mantendo compatibilidade com o servidor e com as cópias existentes.

Convenções deste documento:
- Nomes de campos são citados **literalmente** (`inicio`, `exId`, `feito`...).
- "ms" = epoch em milissegundos (JS `Date.now()`); "s" = epoch em segundos com fração (Python `time.time()`).
- Os documentos são JSON opacos para o servidor: o servidor **nunca valida** a forma de um documento de coleção,
  só que é um objeto JSON e que o `id` é válido. Toda a forma descrita na secção 2 é imposta pelo frontend.

---

## 1. Base de dados SQLite (servidor)

Ficheiro: `$TREINOS_DADOS/treinos.db` (por omissão `./dados/treinos.db`; em produção `/var/lib/treinos/treinos.db`).
Ligação (`ligar()`): `sqlite3.connect(BD, timeout=10)`, `PRAGMA journal_mode=WAL`, `PRAGMA foreign_keys=ON`
(não há foreign keys declaradas, o pragma não tem efeito). Escritas serializadas com um `threading.Lock` global (`_lock`).

### 1.1 Tabelas (DDL exato de `preparar()`)

```sql
CREATE TABLE IF NOT EXISTS estado (chave TEXT PRIMARY KEY, valor TEXT NOT NULL);

CREATE TABLE IF NOT EXISTS utilizadores (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  nome TEXT NOT NULL UNIQUE,
  senha TEXT NOT NULL,
  admin INTEGER NOT NULL DEFAULT 0,
  criado REAL NOT NULL,
  perfil TEXT NOT NULL DEFAULT '{}');

CREATE TABLE IF NOT EXISTS sessoes (
  token TEXT PRIMARY KEY,   -- sha256 hex do token do cookie (nunca o token em claro)
  uid INTEGER NOT NULL,
  criado REAL NOT NULL,
  visto REAL NOT NULL,
  agente TEXT);             -- User-Agent truncado a 200 chars

CREATE TABLE IF NOT EXISTS ativos (uid INTEGER PRIMARY KEY, dados TEXT NOT NULL);

-- uma tabela por coleção: rotinas, treinos, exercicios, medidas, definicoes
CREATE TABLE IF NOT EXISTS {c} (
  uid INTEGER NOT NULL,
  id TEXT NOT NULL,
  dados TEXT NOT NULL,      -- JSON do documento (json.dumps ensure_ascii=False)
  atualizado REAL NOT NULL, -- time.time() do servidor no momento da escrita (s)
  PRIMARY KEY (uid, id));
```

`COLECOES = ("rotinas", "treinos", "exercicios", "medidas", "definicoes")`.

Índices: **nenhum explícito**. Só os índices automáticos (`sqlite_autoindex_*`) das PRIMARY KEY/UNIQUE:
`estado(chave)`, `utilizadores(nome)`, `sessoes(token)`, `{c}(uid,id)`. `ativos.uid` é rowid alias.
Não há índice em `sessoes.uid` (as queries `DELETE ... WHERE uid=?` e `MAX(visto) ... WHERE uid` fazem scan).
`atualizado` é gravado mas **nunca é lido nem devolvido** por nenhum endpoint.

Chaves conhecidas em `estado`:
| chave | valor | notas |
|---|---|---|
| `registos` | `"1"` ou `"0"` | registos abertos; ausente = abertos |
| `ativo` | (legado) JSON do treino em curso antes das contas | migrado para `ativos` uid 1 e apagado |
| `segredo` | (legado) palavra-passe global antiga | apagado em cada arranque |

### 1.2 Migrações em `preparar()` (corre em cada arranque, idempotente)

1. `novo = not BD.exists()` (avaliado antes de abrir).
2. `antigas` = coleções que existem **sem** coluna `uid` (esquema pré-contas: `{c}(id, dados, atualizado)`).
3. Se `antigas` e não `novo`: cópia integral com `con.backup()` para
   `treinos-antes-das-contas-%Y-%m-%d-%H%M%S.db` na pasta de dados.
4. Numa transação:
   - cria `estado`, `utilizadores`, `sessoes`, `ativos` se não existirem;
   - para cada coleção antiga: `ALTER TABLE c RENAME TO c_antigo`, cria a nova tabela, copia
     `INSERT INTO c (uid,id,dados,atualizado) SELECT 1, id, dados, atualizado FROM c_antigo`, `DROP TABLE c_antigo`
     (os dados antigos ficam do **uid 1**, que será a primeira conta a ser criada);
   - se existir `estado.ativo`: `INSERT OR REPLACE INTO ativos VALUES (1, valor)` e apaga a chave;
   - `DELETE FROM estado WHERE chave='segredo'`;
   - `DELETE FROM sessoes WHERE visto < now - 180 dias`.

Não há versão de esquema (`user_version` não é usado); a deteção é por introspeção (`PRAGMA table_info`).

### 1.3 Ficheiros auxiliares na pasta de dados
- `copias/treinos-YYYY-MM-DD.db` — backup diário (60 dias).
- `estado-copias.json` — estado das cópias (lido por `GET /api/copias`), ver 3.x.

---

## 2. Coleções e forma dos documentos

Regras comuns a todas as coleções:
- `id`: string que satisfaz `^[A-Za-z0-9_-]{1,64}$` (`ID_VALIDO`). O servidor **sobrescreve** `doc["id"]` com o id do URL no PUT.
- Gerador de ids do cliente: `uid() = Date.now().toString(36) + Math.random().toString(36).slice(2, 8)`
  (ex.: `"m4x9k2abc1de"`, ~14 chars). Prefixos especiais indicados abaixo.
- Documentos são substituídos inteiros (PUT = upsert total). Não há patch.
- `GET /api/dados` devolve cada coleção como array **sem ordem garantida**; o cliente ordena.
- Números são `number` JSON (podem ser decimais). Campos numéricos de séries podem estar **ausentes** ou **`null`**
  (o input handler faz `s[campo] = num(valor)` que devolve `null` para campo vazio).

### 2.1 Tipos de exercício (`tipo`) e campos de série

`COLS` (que campos uma série regista conforme o `tipo` do exercício):

| `tipo` | significado (`TIPOS`) | campos da série | obrigatórios para marcar `feito` |
|---|---|---|---|
| `kg` | Peso e repetições | `kg`, `reps` | `kg`, `reps` |
| `pc` | Peso corporal + carga extra (opcional) | `kg` (carga extra, "+kg"), `reps` | `reps` (`OPCIONAL = {pc:['kg']}`) |
| `reps` | Só repetições | `reps` | `reps` |
| `tempo` | Tempo | `seg` | `seg` |
| `dist` | Distância e tempo | `km`, `min` | `km`, `min` |

Tipo de série (`tipo` da série, `NOME_SERIE`): `"N"` Normal, `"A"` Aquecimento, `"F"` Até à falha, `"D"` Drop set.
Exportação CSV mapeia `{N:'normal', A:'warmup', F:'failure', D:'dropset'}` (formato Hevy).

### 2.2 `exercicios` (exercícios criados pelo utilizador)

A biblioteca base (~140 exercícios) está **no cliente** (`static/biblioteca.js`, `BIBLIOTECA`), não no servidor:
`{ id: "b-<slug>", nome, grupo, equip, tipo, base: true, pctCorp: PCT_CORPORAL[slug] || 0 }`. O Android tem de embutir
esta lista (ids `b-*` são referenciados por treinos/rotinas/notas). Listas fixas:
- `GRUPOS = ["Peito","Costas","Ombros","Bíceps","Tríceps","Antebraço","Quadríceps","Posteriores","Glúteos","Gémeos","Abdominais","Pescoço","Cardio","Corpo inteiro","Outro"]`
- `EQUIPAMENTOS = ["Halteres","Barra","Kettlebell","Elástico","Peso corporal","Banco","Suspensão","Máquina","Polia","Outro"]`

Documento guardado (`formEx`):
```json
{
  "id": "c-m4x9k2abc1de",
  "nome": "Remada no TRX",
  "grupo": "Costas",
  "equip": "Suspensão",
  "tipo": "kg",
  "pctCorp": 0.6,
  "apagado": true
}
```
| campo | tipo | notas |
|---|---|---|
| `id` | string | `"c-" + uid()` (criado na app) ou `"c-hevy-" + slug(titulo)` (import Hevy, slug ≤ 50 chars `[a-z0-9-]`) |
| `nome` | string | ≤ 80 (maxlength do input), obrigatório |
| `grupo` | string | um de `GRUPOS` (Hevy: `"Outro"`) |
| `equip` | string | um de `EQUIPAMENTOS` (Hevy: `"Outro"`) |
| `tipo` | `"kg"\|"pc"\|"reps"\|"tempo"\|"dist"` | |
| `pctCorp` | number | opcional; `0`, `0.5`, `0.65`, `0.85`, `1`. Ausente nos criados pelo import Hevy e em docs antigos → tratar como 0 |
| `apagado` | boolean | opcional; **soft delete** (`apagarEx` faz PUT com `apagado:true`; nunca DELETE). Escondido de listas mas resolvível por id |

Edição: `{ ...atual, id, nome, grupo, equip, tipo, pctCorp }` (preserva campos desconhecidos). Exercícios `base` não são editáveis.
Id desconhecido resolve para `{ id, nome: 'Exercício removido', grupo: '', equip: '', tipo: 'kg' }`.

### 2.3 `rotinas`

```json
{
  "id": "m4x9k2abc1de",
  "nome": "Superior",
  "notas": "",
  "ordem": 2,
  "exercicios": [
    { "exId": "b-supino-halteres", "series": 4, "reps": "8-12", "kg": 22.5, "descanso": 90, "ss": "sm4xa1b2c3d4" },
    { "exId": "b-remada-halter",   "series": 4, "reps": "10",   "kg": null, "descanso": 90, "ss": "sm4xa1b2c3d4" },
    { "exId": "b-prancha",         "series": 3, "reps": "45",   "kg": null, "descanso": 60, "ss": null }
  ]
}
```
| campo | tipo | notas |
|---|---|---|
| `id` | string | `uid()` |
| `nome` | string | trim, obrigatório, ≤ 60 |
| `notas` | string | pode ser `""`; exemplos: `"Rotina de exemplo: ajusta à tua vontade."`, `"Criada a partir do Hevy."` |
| `ordem` | integer | ordenação (`ordem ?? 0`, desempate por `nome` localeCompare). Reordenar faz **um PUT por rotina** cujo `ordem` mudou |
| `exercicios[]` | array | ordem = ordem no treino |
| `.exId` | string | `b-*` ou `c-*` |
| `.series` | integer | 1..20 (clamp no input); default 3 |
| `.reps` | **string** | texto livre de objetivo: `"10"`, `"8-12"`, `"30"` (segundos se `tipo='tempo'`). Pode ser `""` |
| `.kg` | number\|null | só relevante para `kg`/`pc` |
| `.descanso` | integer | segundos; valores de `DESCANSOS=[0,30,45,60,75,90,120,150,180,240,300]`; default `DEF.descanso` (90) |
| `.ss` | string\|null | id de superset; **ausente** em rotinas de exemplo e antigas |

Campo transitório `nova: true` só existe em memória durante a criação (removido antes do PUT).

Superset (`ss`): exercícios **consecutivos** com o mesmo valor `ss` formam um superset. `normalizarSS` garante:
grupos de ≥ 2 consecutivos recebem um id novo `"s" + uid()`; um exercício isolado fica `ss: null`.
Ids vindos do Hevy são `"h" + superset_id` antes de normalizar (depois tornam-se `s...`). As letras A, B, C… são
calculadas na UI pela ordem de aparição. O id em si não tem significado.

### 2.4 `treinos` (treinos terminados)

```json
{
  "id": "m4x9k2abc1de",
  "nome": "Superior",
  "rotinaId": "m4x0aa11bb22",
  "inicio": 1765790000000,
  "fim": 1765794200000,
  "notas": "Boa sessão",
  "prs": 1,
  "exercicios": [
    {
      "exId": "b-supino-halteres",
      "nota": "pega neutra",
      "ss": null,
      "descanso": 90,
      "sugKg": 25,
      "semSug": true,
      "semAq": true,
      "series": [
        { "tipo": "A", "kg": 12, "reps": 8, "feito": true },
        { "tipo": "N", "kg": 25, "reps": 10, "feito": true, "rpe": 8.5, "nota": "última custou" },
        { "tipo": "D", "kg": 17.5, "reps": 8, "feito": true }
      ]
    }
  ]
}
```

Treino:
| campo | tipo | notas |
|---|---|---|
| `id` | string | `uid()` (o mesmo id do treino em curso); Hevy: `"h" + djb2(title + "|" + start_time)` em base36 (re-import faz upsert, não duplica) |
| `nome` | string | livre (textarea) |
| `rotinaId` | string\|null | rotina de origem; `null` se treino vazio; **ausente** em treinos Hevy |
| `inicio` | number (ms) | |
| `fim` | number (ms) | definido ao terminar (`Date.now()`); Hevy: `max(end, inicio+60000)`; em edição `fim = inicio + duracao_min*60000` |
| `notas` | string | `""` possível |
| `prs` | integer | nº de exercícios com recorde, calculado no cliente no momento de guardar (cache, não fonte de verdade) |
| `importado` | `"hevy"` | só em treinos importados do Hevy |
| `exercicios[]` | array | só exercícios com ≥ 1 série feita (exceto opção "Guardar só a duração": `[]`) |

Exercício dentro do treino:
| campo | tipo | notas |
|---|---|---|
| `exId` | string | |
| `nota` | string | nota desta sessão (≠ nota fixa) |
| `ss` | string\|null | superset, normalizado |
| `descanso` | integer (s) | |
| `alvo` | `{reps: string, kg: number\|null}`\|null | **existe só no treino em curso**; apagado (`delete e.alvo`) ao terminar |
| `sugKg` | number | opcional: sugestão de sobrecarga aplicada (kg) |
| `semSug` | true | opcional: dica de sugestão dispensada |
| `semAq` | true | opcional: dica de aquecimento dispensada |
| `series[]` | array | ao terminar só ficam séries `feito: true` |

Série:
| campo | tipo | notas |
|---|---|---|
| `tipo` | `"N"\|"A"\|"F"\|"D"` | |
| `feito` | boolean | em treinos guardados é sempre `true`; docs antigos podem não ter o campo (a UI trata `undefined` como feito; recordes usam `feito !== false`) |
| `kg` | number\|null | ausente/null quando não aplicável |
| `reps` | number\|null | |
| `seg` | number\|null | tipo `tempo` |
| `km` | number\|null | tipo `dist` |
| `min` | number\|null | tipo `dist` (minutos, decimal; Hevy: `round(seg/6)/10`) |
| `rpe` | number | opcional; 6, 6.5 … 10; ausente = sem RPE |
| `nota` | string | opcional; ausente = sem nota |

Regras de negócio relevantes (calculadas no cliente):
- 1RM estimado (Epley): `reps === 1 ? kg : kg * (1 + reps/30)`.
- Volume: `tipo ∈ {kg,pc,reps}`: `(extra + pctCorp*pesoCorporal) * reps`, `extra = tipo==='reps' ? 0 : kg`;
  peso corporal = última medida `peso` com `data <= inicio + 1 dia` (ou a primeira). Aquecimentos (`A`) não contam.
- Recorde: métrica principal por tipo (`kg`: 1RM; `pc`: `kg*1000+reps`; `reps`: reps; `tempo`: seg; `dist`: km),
  excluindo `A`, comparando com treinos com `inicio` anterior.

### 2.5 `ativo` (treino em curso) — não é coleção

Guardado em `ativos(uid, dados)` — **um único documento por utilizador**, sem id na chave e sem `atualizado`.
Mesma forma que um treino, mas: sem `fim`, `notas`, `prs`; inclui `alvo`; séries com `feito: false` e campos por preencher.

```json
{
  "id": "m4x9k2abc1de",
  "nome": "Superior",
  "rotinaId": "m4x0aa11bb22",
  "inicio": 1765790000000,
  "exercicios": [
    {
      "exId": "b-supino-halteres", "nota": "", "ss": null, "descanso": 90,
      "alvo": { "reps": "8-12", "kg": 22.5 },
      "series": [ { "tipo": "N", "feito": true, "kg": 22.5, "reps": 12 }, { "tipo": "N", "feito": false }, { "tipo": "N", "feito": false, "kg": null } ]
    }
  ]
}
```
Criação (`comecar` / `novoExTreino`): nº de séries = `alvo.series` || nº de séries da última vez || 3; séries
`{ tipo: (série j da última vez era 'A') ? 'A' : 'N', feito: false }`; `descanso = alvo.descanso ?? último.descanso ?? DEF.descanso`;
`alvo = { reps: alvo.reps || '', kg: alvo.kg ?? null }` (ou `null` se treino vazio/exercício adicionado à mão).
"Repetir treino" passa `{exId, series, descanso, ss}` → `alvo = {reps:'', kg:null}`.
Aquecimento sugerido acrescenta séries `{ tipo:'A', kg, reps, feito:false }` no início.
Nova série copia os valores da última: `{ tipo:'N', feito:false, ...campos de COLS da última }`.
O cronómetro de descanso (`desc`) **não** é persistido (é local).

### 2.6 `medidas`

```json
{ "id": "m4x9k2abc1de", "data": 1765796400000, "notas": "em jejum", "peso": 72.4, "gordura": 18.5, "cintura": 80 }
```
| campo | tipo | notas |
|---|---|---|
| `id` | string | `uid()` |
| `data` | number (ms) | data escolhida às 12:00 locais (`new Date(yyyy-mm-dd + 'T12:00')`) |
| `notas` | string | `""` possível; medidas iniciais do onboarding: `"Medidas iniciais"` |
| `peso` | number | kg |
| `gordura` | number | % |
| `cintura`, `peito`, `anca`, `braco`, `coxa`, `gemeo` | number | cm |

Campos de medida (`CAMPOS_MED`) só presentes se preenchidos (nunca `null`). Pelo menos um obrigatório.

### 2.7 `definicoes` — dois documentos fixos

**`id: "geral"`** (preferências; também em cache no `localStorage['definicoes']`):
```json
{ "id": "geral", "cor": "", "tema": "auto", "descanso": 90, "incKg": 2.5, "sugestoes": true, "som": true, "vibrar": true, "ecra": true, "notif": true }
```
| campo | tipo | valores |
|---|---|---|
| `cor` | string | `""` (laranja padrão `#c63f0b`) ou `#rrggbb` (presets `#d7263d,#d6336c,#7b4fd6,#2563eb,#0e9f9a,#2f9e44,#c98a00` ou livre) |
| `tema` | string | `"auto"`, `"claro"`, `"escuro"` |
| `descanso` | integer | descanso por defeito (de `DESCANSOS`) |
| `incKg` | number | `0.5, 1, 1.25, 2, 2.5, 5` |
| `sugestoes`, `som`, `vibrar`, `ecra`, `notif` | boolean | |
Leitura: `DEF = { ...DEF_BASE, ...doc }`. Escrita: PUT do objeto `DEF` completo, debounce 400 ms.

**`id: "notas-ex"`** (notas fixas por exercício):
```json
{ "id": "notas-ex", "notas": { "b-supino-halteres": "banco na posição 4", "c-m4x9k2abc1de": "cuidado com o ombro" } }
```
`notas`: mapa `exId → string` (≤ 500 chars). Apagar = remover a chave. PUT do mapa completo, debounce 200 ms.
Nota: é um único documento → duas edições concorrentes em dispositivos diferentes perdem-se (LWW sobre o mapa).

### 2.8 Perfil (não é coleção; coluna `utilizadores.perfil`)
Sanitizado no servidor (`limpar_perfil`): só estas chaves, todas opcionais:
| campo | tipo | regra |
|---|---|---|
| `nome` | string | strip, ≤ 60 |
| `sexo` | string | ≤ 30 (UI: `Feminino, Masculino, Outro, Prefiro não dizer`) |
| `nascimento` | string | `YYYY-MM-DD`, ≤ 10, senão descartado |
| `objetivo` | string | ≤ 60 (UI: `Ganhar força, Ganhar massa muscular, Perder gordura, Melhorar a resistência, Manter a forma e a saúde`) |
| `experiencia` | string | ≤ 30 (UI: `Iniciante (menos de 1 ano), Intermédio (1 a 3 anos), Avançado (mais de 3 anos)`) |
| `altura` | number | 50..260, arredondado a 1 decimal; bool rejeitado |
Strings vazias/whitespace são removidas. Chaves desconhecidas descartadas.

---

## 3. Endpoints HTTP

Servidor: `ThreadingHTTPServer` em `0.0.0.0:$TREINOS_PORTA` (8080). `server_version = "BIGorna/2"`.
Em produção atrás de Tailscale serve/funnel (HTTPS terminado no proxy, pedidos chegam de 127.0.0.1).

Cabeçalhos de todas as respostas: `Content-Type` (JSON: `application/json; charset=utf-8`), `Content-Length`,
`Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: same-origin`.
Erros: corpo `{"erro": "<mensagem em português>"}`.

### 3.1 Autenticação e sessões
- Cookie `bigorna=<token>`; `token = secrets.token_urlsafe(32)` (43 chars). Atributos:
  `Path=/; Max-Age=15552000 (180 dias); HttpOnly; SameSite=Lax` + `; Secure` **só** se `X-Forwarded-Proto: https`.
- Na BD guarda-se `sha256(token).hexdigest()`. Validação: sessão existe e `now - visto <= 180 dias` (senão apaga e 401);
  `visto` atualizado no máximo 1×/hora (expiração deslizante). Não há outro meio de auth (sem header `Authorization`).
- Após sessão válida o servidor ainda verifica que a conta existe (`conta(uid)`), senão 401.
- **Proteção CSRF**: POST e PUT exigem `Content-Type` começado por `application/json` (força preflight CORS), senão 400.
  DELETE não exige corpo. Não há CORS configurado (só mesma origem).
- Corpo: `Content-Length` obrigatório para ler; máx. `25 MiB` (`MAX_CORPO`); corpo vazio = `null`.
- IP do cliente (`ip()`): `client_address`, exceto se for `127.0.0.1`/`::1` **e** houver `X-Forwarded-For` → último elemento, ≤ 64 chars.

### 3.2 Palavras-passe
- Hash: `scrypt` com `N=2**15 (32768), r=8, p=1`, sal aleatório de 16 bytes, `dklen` por omissão (64 bytes), `maxmem=64 MiB`.
  Formato guardado: `scrypt$32768$8$1$<sal hex 32>$<hash hex 128>`. Verificação com os parâmetros do próprio registo
  e `hmac.compare_digest`. Formato inválido → falso.
- `HASH_FALSO`: hash de um valor aleatório usado quando o nome não existe (tempo constante, não revela nomes).
- Regras (`senha_valida`): string, ≥ 8 caracteres, ≤ 200, e `senha.lower() != nome.lower()`.
- Nome de utilizador: `strip().lower()` no servidor, regex `^[a-z0-9._-]{3,30}$` (só validada no registo).

### 3.3 Limite de tentativas (memória do processo; reinicia com o servidor)
- Janela `JANELA = 900 s`. Dicionário `_falhas[chave] = [timestamps]`.
- Login: bloqueado (429) se `nome:<nome>` tem ≥ 5 falhas **ou** `ip:<ip>` ≥ 20 falhas nos últimos 15 min.
  Falha regista ambas as chaves; sucesso limpa só `nome:<nome>`. O bloqueio expira quando as falhas saem da janela.
- Mudar palavra-passe / apagar conta: chave `nome:<nome>`, limite 5 (partilhada com o login).
- Registo: chave `registo:<ip>`, máx. 5 contas **criadas com sucesso** por IP por hora (3600 s).

### 3.4 Tabela de endpoints

Sem sessão = 401 `{"erro":"Sessão expirada"}` salvo indicação.

| Método | Caminho | Auth | Corpo | Resposta 200 | Erros |
|---|---|---|---|---|---|
| GET/HEAD | `/api/saude` | não | — | `{"ok":true}` | |
| GET | `/api/registo` | não | — | `{"abertos": bool, "primeira": bool}` (`primeira` = 0 contas) | |
| POST | `/api/entrar` | não | `{"nome": str, "senha": str}` | `{"ok":true}` + `Set-Cookie` | 400 corpo inválido/não-objeto ("Pedido inválido"); 429 bloqueado; 403 "Nome de utilizador ou palavra-passe errados." |
| POST | `/api/registar` | não | `{"nome", "senha"}` | `{"ok":true,"primeira":bool}` + `Set-Cookie` | 403 registos fechados (exceto 1.ª conta); 429 limite IP; 400 nome inválido; 400 senha inválida; 409 nome já existe |
| GET | `/api/conta` | sim | — | `{"id":int,"nome":str,"admin":bool,"criado":s,"perfil":{...}}` + `"registos_abertos":bool` se admin | 401 |
| GET | `/api/dados` | sim | — | `{"rotinas":[],"treinos":[],"exercicios":[],"medidas":[],"definicoes":[],"ativo":obj\|null,"agora":s}` | |
| GET | `/api/exportar` | sim | — | igual a `/dados` + `"formato":"treinos-v1","conta":nome,"exportado":"YYYY-MM-DD HH:MM"`; `indent=1`; `Content-Disposition: attachment; filename="bigorna-copia-YYYY-MM-DD.json"` | |
| PUT | `/api/{colecao}/{id}` | sim | objeto JSON | `{"ok":true}` | 400 JSON inválido / não-objeto ("Formato inválido"); 404 coleção/id inválido |
| DELETE | `/api/{colecao}/{id}` | sim | — | `{"ok":true}` (mesmo que não existisse) | 404 |
| PUT | `/api/ativo` | sim | objeto ou `null` | `{"ok":true}` (`null` apaga) | 400 se não objeto/null |
| DELETE | `/api/ativo` | sim | — | `{"ok":true}` | |
| PUT | `/api/perfil` | sim | objeto perfil | `{"ok":true,"perfil":{sanitizado}}` | 400 "Perfil inválido" |
| POST | `/api/importar` | sim | pacote (secção 5) | `{"ok":true}` | 400 "Ficheiro de cópia inválido" / "Esta cópia não tem dados da tua conta" |
| POST | `/api/sair` | sim | (qualquer JSON, cliente envia `null`) | `{"ok":true}` + cookie apagado (`Max-Age=0`) | |
| POST | `/api/sair-outros` | sim | `null` | `{"ok":true,"terminadas":n}` | |
| POST | `/api/senha` | sim | `{"atual","nova"}` | `{"ok":true}`; termina as **outras** sessões | 429; 403 "A palavra-passe atual está errada."; 400 regra |
| POST | `/api/apagar-conta` | sim | `{"senha"}` | `{"ok":true}` + cookie apagado; apaga coleções, ativo, sessões, utilizador | 400 se admin ("A conta principal não pode ser apagada."); 429; 403 |
| GET | `/api/copias` | admin | — | conteúdo de `estado-copias.json` + `fora_configurada`, `disco_configurado` | 403 não-admin |
| GET | `/api/contas` | admin | — | `[{"id","nome","admin","criado":s,"treinos":int,"visto":s\|null}]` ordenado por id | 403 não-admin |
| PUT | `/api/registos` | admin | `{"abertos": bool}` | `{"ok":true,"abertos":bool}` | não-admin → cai na regra de coleções → 404 |
| POST | `/api/contas/{id}/senha` | admin | `null` | `{"ok":true,"senha":"xxxx-xxxx-xxxx"}` (3× `token_hex(2)`); termina todas as sessões do alvo | 404 se alvo = próprio ou inexistente; não-admin 404 |
| DELETE | `/api/contas/{id}` | admin | — | `{"ok":true}` | 404 se próprio/inexistente; não-admin → 404 |
| GET | outras `/api/*` | sim | — | — | não-admin: 404 "Sem permissão"; admin: 404 "Não encontrado" |

Notas de comportamento:
- `{colecao}` ∈ `rotinas, treinos, exercicios, medidas, definicoes`; `{id}` tem de casar `ID_VALIDO`.
- Em `/api/entrar` e `/api/registar` o corpo tem de ser JSON com `Content-Type: application/json`, senão 400.
- PUT/DELETE validam sessão **antes** de ler o corpo; POST lê o corpo primeiro (400 tem precedência sobre 401 no POST).
- Ordem de verificações no registo: fechado (403) → limite IP (429) → nome (400) → senha (400) → duplicado (409).
- Primeira conta: inserida com `id = 1`, `admin = 1` (herda os dados pré-contas); registo sempre permitido.
- `criado`/`visto`/`agora` em **segundos** (float); documentos usam **ms**.
- Estáticos: GET fora de `/api` sem sessão → 302 `Location: /entrar.html`, exceto `PUBLICOS`
  (`/entrar.html, /estilo.css, /icone*.png, /icone.svg, /manifest.webmanifest, /sw.js`) e `/fonts/*`.
- `estado-copias.json` (escrito por `copia.py`): `local` (s), `local_ficheiro`, `disco` (s), `disco_erro` (str, `""` = ok),
  `disco_livre` (bytes), `fora` (s), `fora_erro`. O cliente avisa o admin se `disco_configurado` e (`disco_erro` ou última cópia > 2 dias).

---

## 4. Como o frontend sincroniza hoje

Modelo: **servidor é a fonte de verdade; cliente sem armazenamento offline** (exceto `localStorage['definicoes']`
para aplicar tema/cor antes de carregar). O service worker nunca faz cache de `/api/`.

1. **Carga total** (`carregar()`): `GET /api/dados` + `GET /api/conta` em paralelo no arranque. Substitui todo o estado
   em memória (`S.exercicios`, `S.rotinas`, `S.ativo`, `S.medidas` ordenadas por `data` asc, `S.treinos` por `inicio` desc,
   `DEF` de `definicoes/geral`, `NOTAS` de `definicoes/notas-ex`). Falha → ecrã "Sem ligação ao servidor".
2. **Escritas por documento**, imediatas, *optimistic-after-success* (atualiza o estado local só depois do 200,
   exceto ordem de rotinas e ativo): `PUT /api/{colecao}/{id}` com o documento completo; `DELETE` para treinos,
   rotinas, medidas. Exercícios: soft delete via PUT `apagado:true`. Falha → toast "Não foi possível guardar: …";
   **sem retry nem fila**. 401 → redireciona para `/entrar.html`.
3. **Treino em curso**: cada alteração (`mudou()` → `guardarAtivo()`) faz `PUT /api/ativo` com o objeto inteiro,
   **debounce 500 ms**. Terminar: `PUT /api/treinos/{id}` (id = id do ativo) e depois `DELETE /api/ativo`
   (+ opcional `PUT rotinas/{rotinaId}` se o utilizador escolher atualizar a rotina). Descartar: `DELETE /api/ativo`.
   Começar um treino com outro em curso pede confirmação e substitui.
4. **Sync ao voltar** (`visibilitychange` → `visible`): se não há escritas pendentes (`pendente == 0`), nem edição de treino
   passado (`edicao`), nem edição de rotina (`rotEd`), nem modal aberto → `carregar()` de novo; re-render só se
   mudou `[S.ativo, nº treinos, S.rotinas, nº exercicios]`. Permite continuar o treino noutro dispositivo.
5. **Sem polling**, sem SSE/WebSocket, sem ETag/If-Match. Os únicos `setInterval` são UI (relógio 1 s, descanso 250 ms).
6. **Conflitos**: *last write wins* por ordem de chegada ao servidor, documento inteiro. O servidor não compara versões
   (`atualizado` é só server-time, nunca lido). Casos com perda de dados:
   - dois dispositivos com o mesmo treino em curso aberto: cada PUT do `ativo` substitui o outro (séries marcadas num
     dispositivo podem desaparecer);
   - terminar num dispositivo enquanto o outro ainda envia `PUT /api/ativo` → o ativo "ressuscita" depois do DELETE;
   - `definicoes/notas-ex` e `definicoes/geral` são documentos únicos (mapa inteiro);
   - DELETE é físico: um PUT atrasado de outro dispositivo recria o documento apagado (sem tombstones);
   - o servidor não devolve nada que permita sync incremental (`GET /dados` é sempre tudo).
7. Operações em lote: o import do Hevy e "Repor cópia" usam `POST /api/importar` (upsert em massa) seguido de `carregar()`.

---

## 5. Formatos de cópia / importação

### 5.1 `treinos-v1` (cópia por conta; `GET /api/exportar` e importável)
```json
{
 "formato": "treinos-v1",
 "conta": "tiago",
 "exportado": "2026-12-15 08:30",
 "agora": 1765787400.123,
 "rotinas": [ ... ],
 "treinos": [ ... ],
 "exercicios": [ ... ],
 "medidas": [ ... ],
 "definicoes": [ {"id":"geral",...}, {"id":"notas-ex","notas":{...}} ],
 "ativo": { ... } | null
}
```
Documentos exatamente como na secção 2. `conta`, `agora`, `ativo` são ignorados na importação.
Variante pré-contas gerada por `copia.py` (BD antiga): `{formato:"treinos-v1", exportado, <5 coleções>}` (sem `conta`/`ativo`).
Variante gerada pelo import Hevy no cliente: `{formato:"treinos-v1", exercicios:[novos], treinos:[...], rotinas:[...]}`.

### 5.2 `treinos-v2` (cópia completa do servidor; `copia.py` → `treinos.json` no git e `treinos-YYYY-MM-DD.json` no disco)
```json
{
 "formato": "treinos-v2",
 "exportado": "2026-12-15 03:30",
 "contas": [
  { "formato": "treinos-v1", "nome": "tiago", "perfil": { "nome": "Tiago", "altura": 178.0 },
    "definicoes": [...], "exercicios": [...], "medidas": [...], "rotinas": [...], "treinos": [...] }
 ]
}
```
- JSON com `indent=1, sort_keys=True, ensure_ascii=False`; documentos de cada coleção ordenados por `id`.
- Sem palavras-passe, sem sessões, **sem `ativo`**.
- Se a BD tem dados mas ainda nenhuma conta: `contas = [{formato:"treinos-v1", nome: null, <coleções do uid 1>}]` (sem `perfil`).
- O backup `.db` diário (`copias/treinos-YYYY-MM-DD.db`, 60 dias) é cópia SQLite integral (inclui hashes e sessões).

### 5.3 Semântica de `importar(uid, nome, pacote)` no servidor
1. Se `formato == "treinos-v2"`: escolhe `contas[]` com `nome == <nome da conta autenticada>`; nenhum → 400
   "Esta cópia não tem dados da tua conta".
2. Senão exige `formato == "treinos-v1"` (qualquer outro → 400 "Ficheiro de cópia inválido").
3. Para cada coleção em `COLECOES`, para cada elemento que seja objeto e cujo `str(doc.id)` case `ID_VALIDO`:
   upsert `(uid, id)` com o documento tal qual (`atualizado = now`). Inválidos são ignorados silenciosamente.
4. **Merge, não substituição**: nada é apagado; ids iguais são sobrescritos. `perfil` e `ativo` não são importados.
   Tudo numa transação.

### 5.4 Importação num cliente Android (recomendação)
- Aceitar `treinos-v1` e `treinos-v2` (no v2 escolher a conta por `nome`, ou deixar o utilizador escolher se houver várias
  / `nome: null`).
- Ler documentos de forma tolerante (Kotlin `kotlinx.serialization` com `ignoreUnknownKeys = true`, `coerceInputValues`,
  todos os campos opcionais com default) e **preservar campos desconhecidos** (guardar o JSON original numa coluna `raw`
  e reescrever por merge), porque o servidor e a web app podem acrescentar campos.
- Defaults a aplicar: `feito` ausente → `true` em treinos terminados; `ss` ausente → null; `pctCorp` ausente → 0;
  `ordem` ausente → 0; `rpe`/`nota` ausentes → sem valor; `apagado` ausente → false.
- Fazer upsert por `id` (mesma semântica do servidor) e, se houver servidor, enviar via `POST /api/importar` ou PUTs.
- Import do Hevy (`workouts.csv`): colunas `title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe,set_notes,muscle_group`;
  datas `"Nov 26, 2026, 7:06 AM"`, `"26 Nov 2026, 07:06"` ou ISO; mapeamento de nomes em `HEVY` (`biblioteca.js`).
  A mesma estrutura de colunas é usada pela exportação CSV da app.

---

## 6. Recomendações para o protocolo de sync (Android ↔ servidor)

### 6.1 Modelo
- **Room como fonte local de verdade** (offline-first); a UI lê sempre do Room. Escritas vão para o Room e para uma
  *outbox*; um worker envia-as logo que haja rede (WorkManager com `NetworkType.CONNECTED` + envio imediato em foreground).
- Granularidade: **documento**, *last-write-wins* com `updatedAt` gerado pelo cliente que edita (ms) e desempate por
  `deviceId`/`rev`. Suficiente para este domínio (1 utilizador, poucos dispositivos).
- **Tombstones** para todos os deletes (incluindo `ativo`), mantidos ≥ 180 dias (vida da sessão) ou para sempre (são pequenos).

### 6.2 Alterações necessárias no servidor
1. Esquema (migração em `preparar()`, deteção por `PRAGMA table_info` como já se faz):
   ```sql
   ALTER TABLE {c} ADD COLUMN apagado INTEGER NOT NULL DEFAULT 0;   -- tombstone
   ALTER TABLE {c} ADD COLUMN cliente_ts REAL;                      -- updatedAt do cliente (ms)
   ALTER TABLE {c} ADD COLUMN seq INTEGER;                           -- cursor monotónico do servidor
   CREATE INDEX IF NOT EXISTS {c}_uid_seq ON {c}(uid, seq);
   -- ativos: passar a ter id/cliente_ts/seq/apagado também (ou tratar "ativo" como 6.ª coleção com id fixo "atual")
   CREATE TABLE IF NOT EXISTS seq (uid INTEGER PRIMARY KEY, valor INTEGER NOT NULL);  -- contador por utilizador
   CREATE INDEX IF NOT EXISTS sessoes_uid ON sessoes(uid);
   ```
   Preencher `seq` dos registos existentes (por `atualizado`) e `cliente_ts = atualizado*1000`.
2. Escrita condicional: `PUT /api/{c}/{id}` aceita `updatedAt` (no corpo, p. ex. campo reservado `_ts`, ou header
   `X-Updated-At`) e só aplica se `updatedAt > cliente_ts` guardado (ou igual com desempate). Resposta inclui
   `{"ok":true,"aplicado":bool,"seq":n,"doc":<versão vencedora>}` para o cliente corrigir o Room se perdeu.
   Alternativa mais rigorosa: `If-Match: <rev>` → 409 com o doc atual.
3. DELETE passa a gravar tombstone (`apagado=1`, `dados` mínimo `{id}`, `cliente_ts`, novo `seq`), também condicionado a LWW.
   `GET /api/dados` (compatibilidade web) continua a devolver só não-apagados.
4. **Pull incremental**: `GET /api/mudancas?desde=<seq>` → `{"seq": <max>, "docs":[{"colecao","id","apagado","ts","dados"}], "ativo": ...}`.
   Primeira sync = `desde=0`. Paginação (`limite`) recomendada.
5. **Push em lote**: `POST /api/sync` com `{ "mudancas":[{colecao,id,ts,apagado,dados}] , "desde": seq }` →
   aplica LWW numa transação e devolve as mudanças remotas desde `seq` (um round-trip por sync).
6. **Instant sync**: canal de notificação leve — SSE `GET /api/eventos` (stdlib consegue: resposta chunked mantida aberta
   numa thread do `ThreadingHTTPServer`) a emitir `{"seq":n}` sempre que o utilizador muda algo; o cliente faz pull.
   Fallback: pull ao `ON_START` do processo/ecrã + a cada 15–30 s enquanto há treino em curso. FCM não é opção prática
   (servidor caseiro, sem Google).
7. **Auth para app nativa**: aceitar `Authorization: Bearer <token>` além do cookie (mesma tabela `sessoes`);
   `POST /api/entrar` devolver também `{"token": ...}` quando pedido (p.ex. `{"cliente":"android"}`), para guardar em
   `EncryptedSharedPreferences`/DataStore. Manter a regra do `Content-Type: application/json`. Útil também:
   `GET /api/sessoes` para listar dispositivos (`agente`).
8. Manter `POST /api/importar` mas com LWW opcional (não sobrescrever docs mais recentes) e devolver contagens.
9. Considerar incluir `updatedAt` também no `treinos-v1/v2` exportado (como `_ts` por doc) para que restaurar uma cópia
   não "ganhe" a dados mais recentes.

### 6.3 Treino em curso (`ativo`)
- Tratá-lo como documento sincronizado com `id` = id do treino e `updatedAt`; debounce local 300–500 ms mas **gravar
  já no Room** a cada toque (sobrevive a morte do processo).
- Fluxo terminar = uma operação atómica no servidor (`POST /api/ativo/terminar` com o treino final) que grava
  `treinos/{id}` e tombstone do `ativo` com o mesmo `ts` → evita o "ativo ressuscitado".
- Rejeitar `PUT ativo` cujo `id` corresponda a um treino já terminado (existe em `treinos`) ou cujo `ts` seja
  anterior ao tombstone.
- Opcional, para reduzir perdas com dois dispositivos: merge ao nível de série (por índice + `feito` OR), mas LWW de
  documento com push imediato é aceitável se só um dispositivo é usado de cada vez.

### 6.4 Documentos "mapa" (`definicoes/notas-ex`, `definicoes/geral`)
- Ou fazer LWW por **chave** (guardar `{"notas":{exId:{"t":texto,"ts":ms}}}`), ou dividir em docs individuais
  (`definicoes/nota-<exId>`), evitando perder edições concorrentes. Manter leitura compatível com o formato atual.

### 6.5 Esquema Room sugerido (espelho)
- Uma tabela por coleção com colunas: `id TEXT PK`, `json TEXT` (documento completo, preserva campos desconhecidos),
  `updatedAt INTEGER`, `deleted INTEGER`, `dirty INTEGER`, `serverSeq INTEGER` + colunas derivadas indexadas para queries
  (`treinos.inicio`, `medidas.data`, `rotinas.ordem`, `exercicios.nome/grupo`). Ou tabelas normalizadas
  (`treino`, `treino_exercicio`, `serie`) **mais** o JSON bruto para round-trip fiel.
- Tabela `sync_state(chave, valor)` com o último `seq` e o token.
- Biblioteca base (`b-*`) e mapeamento Hevy como assets da app.
