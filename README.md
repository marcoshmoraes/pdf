# Opendigi PDF — Leitor e Criador de PDF

Desenvolvido por **Marcos Henrique de Moraes** (Marcos Moraes).

Leitor e criador de PDF para Android **gratuito, sem anúncios e sem rastreio**. Funciona 100% offline (o app nem pede permissão de internet).

## Recursos

- **Leitor**: zoom por pinça e toque duplo, ir para página, modo noturno, indicador de página, lembra a última página lida, lista de recentes, PDFs com senha (Android 15+). Abre PDFs vindos de qualquer app ("Abrir com").
- **Scanner de documentos com recorte automático**: fotografe várias páginas e gere um PDF.
- **Imagens para PDF**: escolha fotos da galeria (seletor de fotos do Android, sem pedir permissão), reordene arrastando, página A4 ou do tamanho da imagem.
- **Texto para PDF**: digite ou cole um texto e gere um PDF A4.
- **Impressora de PDF**:
  - *Imprimir* um PDF aberto (impressoras Wi‑Fi ou "Salvar como PDF" do Android).
  - *Converter em PDF*: em qualquer app, use **Compartilhar → Converter em PDF** com imagens ou texto.

Tecnologia: Kotlin, `android.graphics.pdf.PdfRenderer` (renderização nativa do Android) e um gerador de PDF próprio que grava as fotos como JPEG (arquivos pequenos). Sem bibliotecas de terceiros além do AndroidX/Material.

## Baixar o APK

Veja a aba [Releases](../../releases). Cada versão traz:

| Arquivo | Para quê |
|---|---|
| `Opendigi-PDF-X.Y.Z-debug.apk` | Instalar e testar no celular |
| `Opendigi-PDF-X.Y.Z.apk` | Versão final assinada (quando a chave estiver configurada) |
| `Opendigi-PDF-X.Y.Z.aab` | Enviar para a Google Play Console |

Cada push na `main` também gera os arquivos em **Actions → Android build → Artifacts**.

## Material da Play Store

Ícone, imagem de destaque, capturas de tela, logo do desenvolvedor e textos da ficha estão em [`play-store/`](play-store/FICHA-PLAY-STORE.md). As imagens são geradas a partir de `play-store/src/assets.html` com `node play-store/src/render.js play-store/src/assets.html play-store`.

## Compilar localmente

Requisitos: JDK 17 e Android SDK (ou Android Studio).

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew bundleRelease        # app/build/outputs/bundle/release/app-release.aab
```

## Publicar na Play Store

1. **Chave de upload**: crie (ou use a que já foi gerada para você) um keystore:
   ```bash
   keytool -genkeypair -keystore pdf-opendigi-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```
   Nunca envie o `.jks` para o Git (o `.gitignore` já bloqueia).
2. **Assinatura no GitHub Actions**: em *Settings → Secrets and variables → Actions*, crie:
   `KEYSTORE_BASE64` (saída de `base64 -w0 pdf-opendigi-upload.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
   **Ou localmente**: crie `keystore.properties` na raiz:
   ```properties
   storeFile=/caminho/pdf-opendigi-upload.jks
   storePassword=...
   keyAlias=upload
   keyPassword=...
   ```
3. **Nova versão**: altere o número em [`version.txt`](version.txt) (ex.: `1.0.1`) e faça commit na `main`. O Actions compila e cria a Release `v1.0.1` com APK e AAB. (Também funciona criando uma Release ou tag `vX.Y.Z` pelo GitHub.) O `versionCode` é o número da execução do Actions, sempre crescente, como a Play Store exige.
4. Na **Play Console**: crie o app, ative a *Assinatura de apps do Google Play*, envie o `.aab`.
   - Política de privacidade: use o link do arquivo [PRIVACY.md](PRIVACY.md).
   - Segurança dos dados: declare que o app **não coleta nem compartilha dados**.
   - Anúncios: **não contém anúncios**.

O `applicationId` é `com.opendigi.pdf` (não pode mudar depois de publicado).
