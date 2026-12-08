# Parte 2 · Instalar a aplicação Treinos no portátil

Faz isto depois de terminares a [Parte 1](1-instalar-linux.md). Todos os comandos são para colar no PowerShell, já ligada ao portátil com `ssh alexandra@ENDEREÇO`.

Tempo previsto: 10 minutos.

## Passo 1 · Descarregar o código

O código está no repositório `App_gin-sio` do teu GitHub. Como o repositório é público, não precisa de chaves:

```
git clone https://github.com/TiagOCABr-AL/App_gin-sio.git ~/treinos
```

(Público quer dizer que qualquer pessoa pode ver o código. Os teus treinos nunca vão para o GitHub: ficam só no portátil.)

## Passo 2 · Confirmar que descarregou

```
ls ~/treinos
```

Deves ver, entre outros, `server.py`, `instalar.sh` e a pasta `static`.

## Passo 3 · Instalar

```
cd ~/treinos
sudo ./instalar.sh
```

O instalador pergunta se queres uma palavra-passe para a aplicação. Recomendo que sim, mesmo em casa: qualquer pessoa ligada à tua Wi-Fi conseguiria abrir a aplicação sem ela. Só a pedes uma vez em cada dispositivo.

No fim aparece:

```
✔ Instalado. Abre no telemóvel ou no computador:  http://192.168.1.73
```

Esse é o teu link.

## Passo 4 · Pôr no telemóvel e no computador

- **Android (Chrome):** abre o link, toca nos três pontos ⋮ e escolhe **Adicionar ao ecrã principal**.
- **iPhone (Safari):** abre o link, toca no botão de partilhar e escolhe **Adicionar ao ecrã principal**.
- **Computador:** abre o link e guarda-o nos favoritos.

O telemóvel e o computador têm de estar ligados à Wi-Fi de casa.

## O que fica a funcionar sozinho

- A aplicação arranca sozinha sempre que o portátil liga (por exemplo, depois de uma falha de luz).
- Todas as noites, às 3h30, é feita uma cópia da base de dados em `/var/lib/treinos/copias`. Ficam guardados os últimos 60 dias.
- Na aplicação, em **Histórico → Cópias de segurança**, podes descarregar uma cópia completa para o telemóvel ou computador. Faz isso de vez em quando: se o disco do portátil avariar, as cópias que estão nele também se perdem.

## Atualizar a aplicação

Quando houver uma versão nova:

```
cd ~/treinos
./atualizar.sh
```

## Comandos úteis

| Para quê | Comando |
|---|---|
| Ver se a aplicação está a correr | `systemctl status treinos` |
| Ver os últimos erros | `journalctl -u treinos -n 30` |
| Reiniciar a aplicação | `sudo systemctl restart treinos` |
| Fazer uma cópia agora | `TREINOS_DADOS=/var/lib/treinos python3 ~/treinos/copia.py` |
| Mudar a palavra-passe | `sudo nano /etc/treinos.env`, muda o texto depois de `TREINOS_SENHA=`, grava com Ctrl+O e sai com Ctrl+X; depois reinicia a aplicação |
| Desligar o portátil em segurança | `sudo poweroff` |
