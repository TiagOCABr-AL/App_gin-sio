# Protocolo de sincronização (app Android ↔ servidor de casa)

O servidor (`rust/servidor`, com `server.py` de reserva; SQLite) está no portátil, acessível pelo Tailscale
(`tailscale serve` → `https://bxtjservidor.<tailnet>.ts.net`) ou na rede de casa (`http://192.168.1.122`).
A app web antiga continua a funcionar (endpoints atuais mantêm-se).

## Princípios
- **Local primeiro.** A app guarda tudo num ficheiro local e funciona sem rede. Cada alteração entra numa
  fila (outbox) e é enviada quando houver ligação.
- **Granularidade = documento**, *last-write-wins* pelo carimbo `ts` (ms, relógio do dispositivo que editou).
  Empate: ganha o que chega depois.
- **Apagar = tombstone** (`apagado: 1`), guardado para sempre, para que um dispositivo atrasado não ressuscite docs.
- **Cursor `seq`**: contador monotónico **por utilizador** no servidor; cada documento gravado recebe o próximo
  `seq`. Pull incremental = "dá-me tudo com `seq > desde`".
- **Ao vivo**: canal SSE `GET /api/eventos` emite o `seq` atual sempre que algo muda para aquele utilizador;
  a app faz logo uma sincronização. O servidor em Rust manda os próprios documentos, se a app os pedir (ver em baixo).

## Coleções
`rotinas`, `treinos`, `exercicios`, `medidas`, `definicoes` (ids `geral`, `notas-ex`) e **`estado`**
(id único `ativo` = treino em curso). Documentos com a forma JSON da app web (`docs/spec/01-dados-servidor.md` §2).
Ids: `^[A-Za-z0-9_-]{1,64}$`.

## Autenticação
- `POST /api/entrar` e `POST /api/registar` aceitam `{"nome","senha","cliente":"android"}`; com `cliente`
  a resposta inclui `"token": "<token>"` (além do cookie). Mesma tabela `sessoes`, mesmas regras e limites.
- Todos os pedidos da app levam `Authorization: Bearer <token>`. O cookie continua a funcionar para a web.
- 401 `{"erro":"Sessão expirada"}` → a app volta ao ecrã de entrada (os dados locais ficam até sair).
- POST/PUT continuam a exigir `Content-Type: application/json`.

## `POST /api/sync`
Pedido:
```json
{
  "desde": 1234,
  "mudancas": [
    {"colecao": "treinos", "id": "m4x9k2abc1de", "ts": 1765794200000, "apagado": false, "dados": { ... }},
    {"colecao": "estado",  "id": "ativo",        "ts": 1765794200000, "apagado": true}
  ]
}
```
- Aplica todas as mudanças **numa transação**, cada uma só se `ts >= ts guardado` (ou o doc não existir).
- Regra do treino em curso: uma mudança `estado/ativo` não apagada cujo `dados.id` já exista em `treinos`
  (não apagado) é **rejeitada** (evita o "treino ressuscitado").
- `dados` tem de ser objeto (exceto quando `apagado`); o servidor força `dados.id = id` (exceto em `estado`).
- Máx. 2000 mudanças por pedido (a app parte em blocos).

Resposta 200:
```json
{
  "seq": 1290,
  "aplicadas": 2,
  "rejeitadas": [{"colecao": "estado", "id": "ativo"}],
  "mudancas": [
    {"colecao": "rotinas", "id": "...", "ts": 1765790000000, "apagado": false, "seq": 1240, "dados": { ... }},
    {"colecao": "treinos", "id": "...", "ts": 1765790000000, "apagado": true,  "seq": 1241}
  ],
  "mais": false,
  "agora": 1765794201.5
}
```
- `mudancas`: todos os docs com `seq > desde`, por ordem de `seq`, **incluindo os que este pedido acabou de
  gravar** (a app usa-os para confirmar), até 5000; se houver mais, `"mais": true` e a app repete com `desde = seq`
  devolvido. `seq` devolvido = maior `seq` incluído (ou o atual se nada).
- `rejeitadas`: mudanças do pedido que não foram aplicadas (ts mais antigo ou regra do treino em curso). A versão
  atual do servidor desses docs vem no início de `mudancas` (mesmo com `seq <= desde`); a app substitui a cópia local
  e retira a mudança da fila.
- Primeira sincronização: `desde = 0` → recebe tudo.
- Erros: 400 `{"erro": "..."}` (pedido inválido), 401, 413 (corpo > 25 MiB).

## `GET /api/eventos` (Server-Sent Events)
- Cabeçalhos: `Content-Type: text/event-stream`, `Cache-Control: no-store`, sem `Content-Length`; ligação
  mantida aberta. Auth por Bearer.
- Ao ligar envia `data: {"seq": N}\n\n`; depois envia de novo sempre que o `seq` do utilizador muda;
  a cada 25 s envia `: ping\n\n` (mantém a ligação viva através do proxy do Tailscale).
- A app reconecta com espera exponencial (1 s → 30 s) e faz sempre `/api/sync` ao (re)ligar.

## Sincronização numa só viagem (servidor em Rust)
Tudo opcional: o servidor de reserva ignora estes parâmetros e a app funciona na mesma, com mais um pedido por alteração.

- `GET /api/eventos?dados=1&desde=N&disp=ID`: os eventos trazem o que mudou, na forma de `mudancas` de `/api/sync`:
  `{"seq": 1291, "desde": 1290, "mudancas": [...]}`. `desde` = contador antes da alteração. A app só aplica o evento se já
  tiver tudo até `desde`; senão, sincroniza. O primeiro evento traz o que falta a partir de `desde=N`.
  Alterações muito grandes (mais de 200 documentos ou 256 KB) vêm só como `{"seq": N}`.
- `ID` identifica a app aberta (novo a cada arranque) e vai também no cabeçalho `X-Dispositivo` dos pedidos. Do que essa
  app gravou, o canal só lhe diz `{"seq": N, "desde": A, "proprio": true}`: a confirmação vem na resposta ao pedido dela.
- `"eco": false` em `/api/sync`: os documentos que o pedido gravou voltam só como
  `"confirmadas": [{"colecao", "id", "ts", "seq"}]`, sem os dados. `mudancas` traz o resto, como sempre.
- `GET /api/dados` e as gravações da app web devolvem também `"seq"`.

## Outros endpoints usados pela app
Iguais aos atuais (§3.4 da spec 01), com Bearer: `GET /api/conta`, `PUT /api/perfil`, `POST /api/sair`,
`POST /api/sair-outros`, `POST /api/senha`, `POST /api/apagar-conta`, `GET /api/registo`, `PUT /api/registos`,
`GET /api/contas`, `POST /api/contas/{id}/senha`, `DELETE /api/contas/{id}`, `GET /api/saude`.

## Treinos partilhados entre contas
Cada conta mostra às outras os treinos terminados, até os desligar. Para quem nunca escolheu, está ligado. O estado é
uma coluna de `utilizadores`, e não um campo de `definicoes`, para uma app antiga não o apagar ao regravar o documento.

- `GET /api/conta` traz `"partilha": true|false`. Sem o campo, o servidor ainda não tem a partilha.
- `PUT /api/partilha` com `{"ligada": bool}` → `{"ok": true, "partilha": bool}`.
- `GET /api/partilhados?antes=<ms>&n=30` → treinos das outras contas, do mais recente para o mais antigo:
  `{"pessoas": [{"id", "nome"}], "treinos": [{"pessoa", "id", "nome", "inicio", "fim", "prs", "exercicios": [...]}], "mais"}`.
  Página seguinte: `antes` = `inicio` do último treino recebido. Uma página pode passar de `n`, porque treinos com o
  mesmo `inicio` vão sempre juntos.
- Cada exercício traz `exId`, `ss` e `series` (`tipo`, `kg`, `reps`, `seg`, `km`, `min`); se foi criado por essa pessoa,
  também `nome`, `grupo` e `tipo`. Notas, RPE, rotina, medidas e perfil nunca saem do servidor.
- A app guarda a primeira página em `partilhados.json` para se ver sem rede, e apaga-a ao sair da conta.

## Compatibilidade com a app web
- `GET /api/dados` devolve só docs não apagados; `ativo` vem de `estado/ativo`.
- `PUT/DELETE /api/{colecao}/{id}` e `PUT/DELETE /api/ativo` passam a gravar com `ts = agora (servidor)`,
  `seq` novo e tombstone no DELETE, e notificam o canal de eventos.
- Migração automática em `preparar()`: colunas `ts`, `apagado`, `seq` nas coleções; tabela `ativos` passa
  para a coleção `estado` (id `ativo`); `seq` inicial atribuído por ordem de `atualizado`.
