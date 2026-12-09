# Parte 3 · Cópias de segurança no disco externo

O portátil já guarda uma cópia por dia no próprio SSD. Se o SSD avariar, perdes essas cópias também. Este guia põe o portátil a copiar, todas as noites às 03:30, a base de dados para o disco externo **WD Elements 2 TB**.

Tempo previsto: 5 minutos. Comandos para colar no PowerShell, já ligada ao portátil com `ssh bxtj@192.168.1.122`.

**Não é preciso formatar o disco.** O script usa-o como vem de fábrica (NTFS), por isso continuas a poder ligá-lo ao PC com Windows e abrir as cópias. Nada do que já lá está é apagado.

## Passo 1 · Ligar o disco

1. Liga o transformador do disco à corrente.
2. Liga o cabo USB a uma porta do portátil.
3. Confirma que o portátil o vê:

   ```
   lsblk -o NAME,SIZE,TRAN,FSTYPE,LABEL
   ```

   Deve aparecer uma linha com cerca de `1,8T`, `usb` e `ntfs`.

## Passo 2 · Atualizar a aplicação e configurar o disco

```
cd ~/treinos
./atualizar.sh
sudo ./configurar-disco.sh
```

O script:

- encontra o disco USB e identifica-o pelo **UUID** (um número único do disco, por isso não importa em que porta o ligas);
- monta-o sempre em `/mnt/disco`, sozinho, quando é preciso. Se o disco estiver desligado, o portátil arranca na mesma;
- cria a pasta `treinos-copias` no disco e faz logo a primeira cópia.

No fim deve aparecer `✔ Pronto.` e o nome do primeiro ficheiro copiado.

## O que fica no disco

Na pasta `treinos-copias`:

- `treinos-AAAA-MM-DD.db`: a base de dados desse dia (é este ficheiro que serve para repor tudo);
- `treinos-AAAA-MM-DD.json`: os mesmos dados num formato que a aplicação aceita em **Definições → Repor cópia**.

As cópias no disco não são apagadas. Cada uma tem poucos megabytes, por isso os 2 TB chegam para décadas. Sobra espaço em `/mnt/disco` para outras coisas.

## Se o disco não estiver ligado

A cópia dessa noite não vai para o disco (a do SSD faz-se na mesma). A aplicação mostra um aviso em **Rotinas** e em **Definições → Cópias de segurança**. Liga o disco e o aviso desaparece depois da cópia seguinte. Para fazer a cópia logo:

```
sudo systemctl start treinos-copia
```

## Desligar o disco em segurança

O disco desmonta-se sozinho 10 minutos depois da última utilização. Para o desligar antes disso:

```
sudo umount /mnt/disco
```

Se o ligares ao Windows, usa **Ejetar** antes de o tirar. Se não o fizeres, o Linux pode recusar-se a montá-lo depois. Resolve-se ligando-o de novo ao Windows e ejetando-o.

## Repor a partir do disco

Se um dia precisares, no PC com Windows abre a pasta `treinos-copias`, escolhe o `.json` mais recente e carrega-o na aplicação em **Definições → Repor cópia**.
