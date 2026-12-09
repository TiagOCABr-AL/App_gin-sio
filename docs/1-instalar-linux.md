# Parte 1 · Transformar o portátil ASUS num servidor

Este guia instala o Ubuntu Server 26.04 LTS (64 bits) no ASUS K55VM. No fim, o portátil fica ligado em casa, com a tampa fechada, e consegues controlá-lo a partir do teu computador principal. A aplicação de treinos instala-se depois, na Parte 2.

Tempo previsto: cerca de uma hora, quase toda à espera de downloads e instalações.

> **Atenção: a instalação apaga tudo o que está no portátil.** Se lá tiveres fotografias ou documentos, copia-os antes para outro sítio.

## O que precisas

- Uma pen USB com pelo menos 4 GB. Vai ser apagada.
- O teu computador principal, para descarregar o sistema e preparar a pen.
- O portátil ligado à corrente.
- De preferência, um cabo de rede entre o portátil e o router. Funciona por Wi-Fi, mas o cabo é mais estável para um aparelho que vai estar sempre ligado.

## Passo 1 · Descarregar o Ubuntu Server

1. No computador principal, abre <https://ubuntu.com/download/server>.
2. Escolhe **Ubuntu Server 26.04.1 LTS** e descarrega. O ficheiro chama-se `ubuntu-26.04.1-live-server-amd64.iso` e tem cerca de 3 GB.

Porquê este sistema: é gratuito, tem atualizações de segurança garantidas até 2031 e a versão Server precisa de apenas 1,5 GB de memória (o portátil tem 4 GB). Não tem ambiente gráfico, o que é bom: gasta menos e é mais estável.

## Passo 2 · Preparar a pen USB

1. Descarrega e instala o **balenaEtcher** em <https://etcher.balena.io>.
2. Abre-o e carrega em **Flash from file**, escolhendo o ficheiro `.iso` do passo anterior.
3. Em **Select target**, escolhe a pen USB. Confirma que é mesmo a pen, pelo tamanho.
4. Carrega em **Flash!** e espera que termine (5 a 10 minutos). Se o Windows disser que a pen precisa de ser formatada, carrega em Cancelar.

## Passo 3 · Arrancar o portátil pela pen

1. Com o portátil desligado, liga a pen USB e o cabo de rede.
2. Liga o portátil e carrega repetidamente na tecla **Esc** logo que aparece o logótipo da ASUS. Aparece um menu de arranque.
3. Escolhe a pen USB (pode aparecer como "UEFI: nome da pen"). Se aparecer duas vezes, escolhe a que começa por "UEFI".
4. No menu preto que aparece, escolhe **Try or Install Ubuntu Server**.

**Se a pen não aparecer no menu:** reinicia e carrega repetidamente em **F2** para entrar na BIOS. Em **Security**, põe **Secure Boot Control** em *Disabled*. Em **Boot**, põe **Launch CSM** em *Enabled*. Grava com **F10** e tenta outra vez o ponto 2.

## Passo 4 · Instalar

O instalador funciona com o teclado: setas para mudar de opção, Espaço para marcar, Enter para confirmar, Tab para saltar entre campos.

| Ecrã | O que escolher |
|---|---|
| Language | **English**. As mensagens do sistema ficam em inglês, mas é muito mais fácil encontrar ajuda se algo correr mal. |
| Keyboard configuration | Layout **Portuguese**, Variant **Portuguese**. |
| Choose the type of installation | **Ubuntu Server** (não a versão *minimized*). |
| Network configuration | Se tens cabo, aparece um endereço tipo `192.168.1.xx`. Aponta-o. Sem cabo, escolhe a placa Wi-Fi e introduz a rede e a palavra-passe. |
| Proxy configuration | Deixa em branco. |
| Ubuntu archive mirror | Deixa como está e avança. |
| Guided storage configuration | **Use an entire disk**, escolhe o SSD Samsung. **Desmarca** *Set up this disk as an LVM group*. |
| Storage configuration | Confirma com **Done** e depois **Continue**. É aqui que o disco é apagado. |
| Profile configuration | *Your name*: o teu nome. *Your server's name*: `bxtjservidor`. *Pick a username*: `bxtj` (só minúsculas, sem acentos). *Password*: uma palavra-passe que não te esqueças. **Escreve-a num papel.** |
| Upgrade to Ubuntu Pro | **Skip for now**. |
| SSH configuration | **Marca** *Install OpenSSH server*. Deixa o resto como está. |
| Featured server snaps | Não marques nada. |

A instalação demora 10 a 20 minutos. Quando aparecer **Reboot Now**, carrega, tira a pen quando o pedir e carrega em Enter.

## Passo 5 · Primeira entrada e descobrir o endereço

1. Depois de reiniciar aparece `bxtjservidor login:`. Escreve `bxtj`, Enter, e a palavra-passe (não aparece nada enquanto escreves, é normal).
2. Escreve este comando e carrega em Enter:

   ```
   hostname -I
   ```

3. Aparece um número tipo `192.168.1.73`. **Aponta-o.** É o endereço do portátil na rede de casa. Daqui para a frente chamo-lhe *ENDEREÇO*.

A partir daqui podes trabalhar a partir do computador principal e copiar e colar os comandos, em vez de os escrever no portátil.

## Passo 6 · Ligar-te ao portátil a partir do computador principal

1. No computador principal (Windows), abre o **PowerShell** (procura "PowerShell" no menu Iniciar).
2. Escreve (o endereço do teu portátil é `192.168.1.122`):

   ```
   ssh bxtj@192.168.1.122
   ```

3. Na primeira vez pergunta *Are you sure you want to continue connecting?*. Escreve `yes` e Enter. Depois mete a palavra-passe.
4. Ficas com `bxtj@bxtjservidor:~$`. Tudo o que escreveres aqui é executado no portátil. Para colar no PowerShell, usa o botão direito do rato.

## Passo 7 · Atualizar o sistema e prepará-lo para ficar sempre ligado

Cola estes blocos um de cada vez. Quando pedir a palavra-passe, é a tua.

**Atualizar tudo** (demora alguns minutos):

```
sudo apt update && sudo apt full-upgrade -y
```

**Não desligar quando fechas a tampa:**

```
sudo mkdir -p /etc/systemd/logind.conf.d
printf '[Login]\nHandleLidSwitch=ignore\nHandleLidSwitchExternalPower=ignore\nHandleLidSwitchDocked=ignore\n' | sudo tee /etc/systemd/logind.conf.d/tampa.conf
```

**Apagar o ecrã ao fim de 1 minuto** (poupa o ecrã e a energia):

```
sudo sed -i 's/^GRUB_CMDLINE_LINUX_DEFAULT="\(.*\)"/GRUB_CMDLINE_LINUX_DEFAULT="\1 consoleblank=60"/' /etc/default/grub
sudo update-grub
```

**Firewall** (só deixa entrar ligações para controlo remoto; a porta da aplicação abre-se na Parte 2):

```
sudo ufw allow OpenSSH
sudo ufw --force enable
```

**Reiniciar para aplicar tudo:**

```
sudo reboot
```

A ligação do PowerShell fecha. Espera um minuto e volta a ligar-te com `ssh bxtj@192.168.1.122`. Se entrar, está tudo bem. Já podes fechar a tampa.

## Passo 8 · Fixar o endereço no router (recomendado)

O router pode dar outro endereço ao portátil depois de um corte de luz, e o link da aplicação deixaria de funcionar. Para o evitar, entra na página do router e procura uma opção chamada *Reserva de DHCP*, *Endereço IP fixo* ou *DHCP estático*, e associa o dispositivo `bxtjservidor` ao *ENDEREÇO* atual. O sítio exato depende do router. Se me disseres qual é o teu operador (MEO, NOS, Vodafone, DIGI) ou o modelo do router, dou-te os passos certos.

## Notas sobre o portátil

- Deixa-o sempre ligado à corrente. A bateria funciona como uma pequena UPS se faltar a luz. Se a bateria estiver inchada (a caixa abaulada ou o teclado levantado), retira-a: é perigoso deixá-la a carregar meses seguidos.
- Põe-no num sítio arejado, com a tampa fechada e a base livre, para não aquecer.
- As atualizações de segurança instalam-se sozinhas (o Ubuntu Server já vem assim configurado).

## Se algo correr mal

Tira uma fotografia ao ecrã e envia-ma, com o passo em que estavas.
