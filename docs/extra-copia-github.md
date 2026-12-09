# Extra · Cópia de segurança no GitHub (opcional)

O disco externo (Parte 3) protege-te de uma avaria do SSD, mas fica em casa ao lado do portátil: não te protege de um roubo, incêndio ou picos de corrente. Este guia, opcional, põe o portátil a enviar também, todas as noites, uma cópia para um **repositório privado no teu GitHub**. Só tu o vês, guarda o histórico de todas as cópias e não tem custos.

Porquê o GitHub e não o Google Drive: desde 2026, para um servidor enviar ficheiros para o Google Drive é preciso criar uma "aplicação" na consola de programadores da Google, com ecrã de consentimento e chaves próprias. Dá muito mais trabalho e a autorização pode expirar. O GitHub já o tens e funciona com uma chave, como fizeste para o código.

Tempo previsto: 10 minutos. Comandos para colar no PowerShell, já ligada ao portátil com `ssh bxtj@192.168.1.122`.

## Passo 1 · Criar o repositório das cópias

No browser, em <https://github.com/new>:

- *Repository name*: `treinos-copias`
- Escolhe **Private** (importante: aqui ficam os teus dados e medidas).
- Não marques mais nada e carrega em **Create repository**.

## Passo 2 · Criar uma chave só para as cópias

No portátil:

```
ssh-keygen -t ed25519 -N "" -f ~/.ssh/copias -C "copias-treinos"
cat ~/.ssh/copias.pub
```

Copia a linha que começa por `ssh-ed25519`. No GitHub, abre o repositório `treinos-copias` → **Settings → Deploy keys → Add deploy key**:

- *Title*: `portátil treinos`
- *Key*: cola a linha
- **Marca** *Allow write access* (a chave precisa de enviar as cópias)
- **Add key**

## Passo 3 · Dizer ao portátil para usar essa chave

```
printf 'Host github-copias\n  HostName github.com\n  User git\n  IdentityFile ~/.ssh/copias\n  IdentitiesOnly yes\n' >> ~/.ssh/config
chmod 600 ~/.ssh/config
ssh -T github-copias
```

Na primeira vez pergunta *Are you sure you want to continue connecting?*. Escreve `yes`. A resposta certa é uma frase como *Hi TiagOCABr-AL/treinos-copias! You've successfully authenticated*.

## Passo 4 · Ligar a pasta das cópias ao repositório

```
git clone github-copias:TiagOCABr-AL/treinos-copias.git /var/lib/treinos/copias-git
git -C /var/lib/treinos/copias-git config user.name "Portátil treinos"
git -C /var/lib/treinos/copias-git config user.email "copias@treinos.local"
echo 'TREINOS_COPIA_GIT=/var/lib/treinos/copias-git' | sudo tee -a /etc/treinos.env
```

(Se o `git clone` disser *You appear to have cloned an empty repository*, é normal.)

## Passo 5 · Atualizar e reinstalar o serviço

```
cd ~/treinos
./atualizar.sh
sudo ./instalar.sh
```

O instalador não volta a pedir a palavra-passe: só atualiza os serviços.

## Passo 6 · Testar já

```
sudo systemctl start treinos-copia
journalctl -u treinos-copia -n 5
```

Deves ver `Cópia fora de casa enviada.` No GitHub, o repositório `treinos-copias` passa a ter um ficheiro `treinos.json`. Na aplicação, em **Definições → Cópias de segurança**, aparece a data da última cópia fora de casa.

## Se um dia precisares de recuperar

1. No GitHub, abre `treinos-copias` → `treinos.json` → botão **Download raw file**.
2. Na aplicação (num portátil novo, por exemplo): **Definições → Repor cópia** e escolhe esse ficheiro.

Para recuperar uma cópia de um dia anterior: no GitHub, abre `treinos.json` → **History**, escolhe o dia e descarrega essa versão.
