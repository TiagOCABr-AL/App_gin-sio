# Parte 2 · Instalar a aplicação Treinos no portátil

Faz isto depois de terminares a [Parte 1](1-instalar-linux.md). Todos os comandos são para colar no PowerShell, já ligada ao portátil com `ssh alexandra@ENDEREÇO`.

Tempo previsto: 10 minutos.

## Passo 1 · Dar ao portátil acesso de leitura ao código

O código está num repositório privado no teu GitHub. O portátil precisa de uma "chave" para o poder descarregar.

1. Cria a chave (cola tudo e carrega em Enter):

   ```
   ssh-keygen -t ed25519 -N "" -f ~/.ssh/id_ed25519 -C "portatil-treinos"
   cat ~/.ssh/id_ed25519.pub
   ```

2. Aparece uma linha que começa por `ssh-ed25519`. Seleciona-a toda e copia-a (no PowerShell, seleciona com o rato e carrega em Enter para copiar).
3. No browser, abre a página do repositório no GitHub, depois **Settings → Deploy keys → Add deploy key**.
   - *Title*: `portátil treinos`
   - *Key*: cola a linha
   - **Não** marques *Allow write access*.
   - Carrega em **Add key**.

   (Se preferires, envia-me essa linha e eu adiciono a chave por ti. Não é secreta: é a parte pública.)

## Passo 2 · Descarregar o código

```
git clone git@github.com:TiagOCABr-AL/treinos.git ~/treinos
```

Na primeira vez pergunta *Are you sure you want to continue connecting?*. Escreve `yes` e Enter.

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
