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

## Licenças

A letra Barlow Condensed (pasta `static/fonts`) está sob a SIL Open Font License, incluída em `static/fonts/OFL.txt`.
