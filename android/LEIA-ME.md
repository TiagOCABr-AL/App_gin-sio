# BIGorna para Android

App nativa (Kotlin + Jetpack Compose) com as funcionalidades e o design da BIGorna web.
Os dados ficam guardados no telemóvel (funciona sem rede) e sincronizam ao vivo com o servidor de casa.

## 1. Atualizar o servidor (uma vez)
No portátil:
```bash
cd ~/treinos && ./atualizar.sh
```
O servidor faz sozinho uma cópia da base de dados (`treinos-antes-da-sincronizacao-*.db`) e acrescenta o que a
sincronização precisa. A app web continua a funcionar.

## 2. Abrir e instalar
1. Android Studio → **File › Open** → escolher esta pasta `android/`.
2. Esperar que o Gradle sincronize (a primeira vez demora; se pedir para atualizar o Android Gradle Plugin, aceitar).
3. Ligar o telemóvel por USB com a depuração USB ativa e carregar em **Run ▶**.
   Para um APK: **Build › Build App Bundle(s) / APK(s) › Build APK(s)** (fica em `app/build/outputs/apk/`).
4. Repetir no segundo telemóvel.

## 3. Primeira vez na app
- **Endereço do servidor:** o endereço do Tailscale do portátil, ex. `https://bxtjservidor.xxxx.ts.net`
  (ou `192.168.1.122` em casa).
- Entrar com a conta que já tens (ou criar uma).
- O Tailscale tem de estar instalado e com sessão iniciada nos telemóveis. Se o servidor não responder, a
  BIGorna pede ao Tailscale para ligar a VPN sozinha.

## Estrutura
- `core/` — lógica pura (regras do treino, estatísticas, importação Hevy, CSV, cópias, sincronização), com testes:
  `./gradlew :core:test`.
  As regras e a sincronização estão em Rust (`../rust`); as bibliotecas para o telemóvel já vêm compiladas.
- `app/` — Android: ecrãs, tema, temporizador de descanso, notificações, Tailscale.
- `docs/` — especificações extraídas da app web e o protocolo de sincronização.
- Detalhes em [ARQUITETURA.md](ARQUITETURA.md).
