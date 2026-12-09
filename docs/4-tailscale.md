# Parte 4 · Tailscale: HTTPS e acesso fora de casa

Com o Tailscale, a aplicação passa a ter um endereço seguro do tipo **https://bxtjservidor.NOME.ts.net**. Ganhas duas coisas:

- o Chrome deixa **instalar a aplicação a sério** (no telemóvel e no PC), sem o truque do `chrome://flags`;
- abres a aplicação **em qualquer sítio** (dados móveis, outro ginásio, férias), e continua a não estar aberta à internet: só entram os teus dispositivos com sessão iniciada no Tailscale.

É gratuito para uso pessoal (até 3 utilizadores e 100 dispositivos). Tempo previsto: 15 minutos.

## Passo 1 · Criar a conta

1. No PC, abre <https://login.tailscale.com/start>.
2. Entra com a tua conta Google (ou Microsoft/GitHub). Usa sempre **a mesma conta** em todos os dispositivos.
3. Se perguntar para que é, escolhe uso pessoal. Podes saltar o resto do assistente.

## Passo 2 · Instalar no portátil (servidor)

No PowerShell do PC: `ssh bxtj@192.168.1.122`. Depois:

```
curl -fsSL https://tailscale.com/install.sh | sh
sudo tailscale up
```

O segundo comando mostra um link `https://login.tailscale.com/a/...`. Abre-o no browser do PC, entra com a mesma conta e carrega em **Connect**. No terminal aparece `Success.`

Deixa o Tailscale passar na firewall:

```
sudo ufw allow in on tailscale0
```

## Passo 3 · Impedir que o servidor saia passado 6 meses

Por defeito, cada dispositivo tem de voltar a iniciar sessão de 180 em 180 dias. No servidor isso não convém.

1. Abre <https://login.tailscale.com/admin/machines>.
2. Na linha do **bxtjservidor**, carrega nos **⋯** → **Disable key expiry**.

## Passo 4 · Ligar o HTTPS

1. Abre <https://login.tailscale.com/admin/dns>.
2. Confirma que o **MagicDNS** está ligado (normalmente já está).
3. Em **HTTPS Certificates**, carrega em **Enable HTTPS** e confirma.

Ainda nesta página, no topo, aparece o **Tailnet name**, algo como `tail1a2b3c.ts.net`. É o *NOME* do endereço.

## Passo 5 · Pôr a aplicação no endereço seguro

No portátil (pelo ssh):

```
sudo tailscale serve --bg 80
```

Fica a correr sozinho, mesmo depois de reiniciar. Para ver o endereço exato:

```
tailscale serve status
```

Mostra uma linha `https://bxtjservidor.NOME.ts.net`. **Aponta-a.** A primeira vez que abrires esse endereço pode demorar uns segundos, porque o certificado está a ser criado.

## Passo 6 · Telemóvel

1. Instala a app **Tailscale** da Play Store.
2. Abre-a, entra com a mesma conta e aceita o pedido de VPN do Android.
3. Deixa o Tailscale **ligado**. Gasta muito pouca bateria e só passa por ele o tráfego para os teus dispositivos.
4. No Chrome, abre `https://bxtjservidor.NOME.ts.net`.
5. Menu **⋮** → **Instalar app**. A aplicação fica com ícone próprio e abre em ecrã inteiro.

Se tinhas o atalho antigo (`http://192.168.1.122`), apaga-o para não te enganares. Se ativaste o ajuste em `chrome://flags`, podes voltar a pô-lo em *Default*.

## Passo 7 · Computador

1. Instala o Tailscale para Windows a partir de <https://tailscale.com/download/windows> e entra com a mesma conta.
2. No Chrome, abre `https://bxtjservidor.NOME.ts.net`.
3. Carrega no ícone de instalar no fim da barra de endereço (ou menu **⋮** → **Transmitir, guardar e partilhar** → **Instalar página como app**).

## Notas

- **Os dados são os mesmos.** É o mesmo servidor, só muda o caminho. Se puseste palavra-passe, pede-a uma vez no endereço novo.
- **O endereço antigo continua a funcionar** em casa (`http://192.168.1.122`), por exemplo se o Tailscale estiver desligado no telemóvel.
- **O ssh também passa a funcionar fora de casa:** `ssh bxtj@bxtjservidor`, com o Tailscale ligado no PC.
- Se a aplicação não abrir fora de casa, vê primeiro se o Tailscale está ligado no telemóvel e se o portátil aparece *Connected* em <https://login.tailscale.com/admin/machines>.
- Para desfazer: `sudo tailscale serve reset`.
