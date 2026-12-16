# BIGorna

Aplicação pessoal para registar treinos de ginásio em casa: rotinas sem limite, supersets, registo de séries (peso, peso corporal com carga extra, repetições, tempo ou distância), histórico, recordes, gráficos de progresso e importação do histórico do Hevy.

Corre num computador em casa (um portátil antigo com Ubuntu Server) e abre-se no telemóvel ou no computador pela Wi-Fi.

Cada pessoa tem a sua conta (nome de utilizador e palavra-passe) e só vê os seus próprios treinos. A primeira conta criada é a conta principal: fica com os dados que já existiam e gere as outras (Definições → Contas).

## Instalação

1. [Instalar o Linux no portátil](docs/1-instalar-linux.md)
2. [Instalar a aplicação](docs/2-instalar-aplicacao.md)
3. [Cópias de segurança no disco externo](docs/3-disco-externo.md)
4. [Tailscale: HTTPS, instalar a app e acesso fora de casa](docs/4-tailscale.md)

## Como está feita

- `server.py`: servidor em Python, só com a biblioteca padrão. Não precisa de instalar nada. Palavras-passe guardadas com scrypt (nunca em texto), sessões aleatórias guardadas só como hash, limite de tentativas erradas e dados separados por conta.
- `static/`: a interface (HTML, CSS e JavaScript simples, sem frameworks).
- `static/biblioteca.js`: a lista de exercícios incluída. Os exercícios que criares na aplicação ficam na base de dados.
- Base de dados SQLite em `/var/lib/treinos/treinos.db`, com cópia diária em `/var/lib/treinos/copias` e no disco externo (`configurar-disco.sh`).
- `instalar.sh` cria o serviço (arranque automático) e a cópia diária; `atualizar.sh` vai buscar a versão nova.

Para experimentar noutro computador: `python3 server.py` e abrir <http://localhost:8080>.

## App Android (sincronização)

A app Android guarda tudo no telemóvel, funciona sem rede e sincroniza com este servidor (protocolo completo em [`android/docs/PROTOCOLO.md`](android/docs/PROTOCOLO.md)). A app web continua a funcionar como antes, com os mesmos dados.

- `POST /api/entrar` / `POST /api/registar` com `"cliente": "android"` no corpo devolvem também `"token"`; a app envia-o em `Authorization: Bearer <token>`.
- `POST /api/sync` — envia as alterações feitas no telemóvel e recebe as que houve desde a última vez (cada documento tem `ts`, `apagado` e `seq`; ganha a alteração mais recente).
- `GET /api/eventos` — canal aberto (Server-Sent Events) que avisa a app logo que algo muda noutro dispositivo ou na app web; envia `: ping` a cada 25 s.

Na primeira vez que arranca com esta versão, o servidor acrescenta à base de dados o que a sincronização precisa (faz antes uma cópia `treinos-antes-da-sincronizacao-….db` na pasta de dados).

**Depois de atualizar o código, corre `./atualizar.sh`** na pasta do projeto: vai buscar a versão nova e reinicia o serviço (`systemctl restart treinos`), que é quando a base de dados é preparada.

Testes do servidor: `python3 -m unittest discover -s testes -v`.

## Licenças

A letra Barlow Condensed (pasta `static/fonts`) está sob a SIL Open Font License, incluída em `static/fonts/OFL.txt`.
