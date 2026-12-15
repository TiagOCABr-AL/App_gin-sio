# Configurar o Firebase para a BIGorna

A app guarda os dados e as contas no Firebase (da Google). O plano gratuito **Spark** chega e sobra para uso
pessoal e de amigos. Isto faz-se uma vez e demora uns 10 minutos. Precisas de uma conta Google.

## 1. Criar o projeto

1. Abre <https://console.firebase.google.com> e entra com a tua conta Google.
2. Carrega em **Criar um projeto** (ou **Adicionar projeto**).
3. Dá-lhe um nome, por exemplo `bigorna`, e carrega em **Continuar**.
4. O Google Analytics não é preciso: desliga-o e carrega em **Criar projeto**.
5. Quando acabar, carrega em **Continuar**. O projeto fica no plano **Spark** (gratuito); não mudes de plano.

## 2. Adicionar a app Android

1. Na página inicial do projeto, carrega no ícone do **Android** (ou em **Adicionar app** → Android).
2. Em **Nome do pacote Android** escreve exatamente: `pt.bigorna.app`
3. A alcunha é opcional (por exemplo `BIGorna`). O campo "SHA-1" pode ficar vazio.
4. Carrega em **Registar app**.
5. Carrega em **Transferir google-services.json**.
6. Copia esse ficheiro para a pasta `app` do projeto, ficando assim:
   `android/app/google-services.json`
   (o nome tem de ser exatamente `google-services.json`).
7. Os passos seguintes do assistente ("Adicionar SDK") já estão feitos no projeto: carrega em **Seguinte** até
   ao fim e depois em **Continuar para a consola**.

> O `google-services.json` não é secreto como uma palavra-passe, mas é do teu projeto: não o publiques num
> repositório público.

## 3. Ligar as contas (Authentication)

1. No menu da esquerda: **Criação** (Build) → **Authentication** → **Começar**.
2. No separador **Método de início de sessão**, escolhe **Email/palavra-passe**.
3. Ativa a primeira opção (**Email/palavra-passe**). Deixa **Link de email** desligado.
4. Carrega em **Guardar**.

As pessoas entram com um nome de utilizador (ex.: `ana`); a app transforma-o num email interno
(`ana@bigorna.app`) que nunca aparece. Não é preciso configurar emails.

## 4. Criar a base de dados (Firestore)

1. No menu da esquerda: **Criação** → **Firestore Database** → **Criar base de dados**.
2. Edição: **Standard** (se perguntar).
3. Localização: escolhe **eur3 (Europa)** (multirregião) ou **europe-west1 (Bélgica)**.
   Atenção: a localização **não pode ser mudada depois**.
4. Regras: escolhe **Iniciar no modo de produção** e carrega em **Criar**.

## 5. Publicar as regras de segurança

Sem este passo a app não consegue ler nem gravar nada.

1. Em **Firestore Database**, abre o separador **Regras**.
2. Apaga todo o texto que lá está.
3. Abre o ficheiro `android/firestore.rules` deste projeto num editor de texto, copia **todo** o conteúdo e
   cola-o na consola.
4. Carrega em **Publicar**. (Se aparecer um erro a vermelho, confirma que copiaste o ficheiro inteiro.)

Sempre que o ficheiro `firestore.rules` mudar numa versão nova da app, repete este passo.

## 6. Primeira conta

1. Compila e instala a app (com o `google-services.json` no sítio certo).
2. Abre a app e cria a tua conta: **a primeira conta criada fica a conta principal** e pode gerir as outras
   (em Definições → Contas).

## 7. Mais tarde (opcional)

- **Fechar a criação de contas**: quando os teus amigos já tiverem conta, em Definições → Contas desliga
  **Permitir criar contas novas**. Quem já tem conta continua a entrar.
- **Bloquear uma conta**: em Definições → Contas. A pessoa deixa de conseguir ver e gravar dados.
- **Palavra-passe esquecida**: como o email é interno, não dá para a repor por email. Na consola:
  1. **Authentication** → **Utilizadores**: procura `<nome>@bigorna.app` e copia o **UID do utilizador**;
  2. **Firestore Database** → **Dados**: apaga o documento `nomes/<nome>` e o documento `utilizadores/<UID>`;
  3. volta a **Authentication** → **Utilizadores** → menu ⋮ da conta → **Eliminar conta**.
  A pessoa cria depois a conta de novo com o mesmo nome (os dados antigos perdem-se, a não ser que ela tenha
  descarregado uma cópia em Definições, que pode repor na conta nova).
- **Ver os dados**: **Firestore Database** → separador **Dados** (`utilizadores` → id da conta → coleções).
- **Custos**: no plano Spark não há cobranças; se um limite diário for atingido (muito improvável), a app
  continua a funcionar sem rede e sincroniza no dia seguinte.
