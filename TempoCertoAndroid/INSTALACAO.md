# Como instalar no Android

## Rota recomendada: GitHub Actions gera o APK
1. Cria um repositorio novo no GitHub (publico = compilacao gratis).
2. Envia TODO o conteudo desta pasta para a raiz do repositorio,
   incluindo a pasta .github.
   Se ela nao subir pelo site, cria o arquivo
   .github/workflows/build-apk.yml direto no GitHub e cola o
   conteudo do arquivo que esta no zip.
3. Aba Actions > "Build APK" > Run workflow
   (ou faz push na branch main).
4. Quando terminar (poucos minutos), abre o run e baixa o artefato
   TempoCerto-APK. Dentro dele esta o app-debug.apk.
5. Passa o APK para o celular (cabo, WhatsApp para ti mesmo,
   Google Drive, tanto faz) e toca nele para instalar.
6. Na primeira vez o Android bloqueia: toca em Configuracoes na
   mensagem, liga "Permitir desta fonte", volta e toca em Instalar.
7. Abre o app, aceita a permissao de notificacao e, se quiser,
   a de localizacao. Widget: segurar espaco vazio da tela inicial
   > Widgets > Tempo Certo.

Pronto. Nao expira, nao precisa renovar, nao precisa loja.
Para atualizar depois: gera um APK novo e instala por cima.
Se o Android reclamar de assinatura diferente, desinstala o antigo
antes (perde favoritos, so isso).

## Alternativa: Android Studio no teu Windows
1. Instala o Android Studio.
2. Open > escolhe esta pasta. Ele baixa o SDK na primeira vez.
3. Build > Build App Bundle(s) / APK(s) > Build APK(s), ou liga o
   celular com depuracao USB e aperta Run.

## Se der erro na compilacao
Me manda o log do passo "Compilar APK" que eu corrijo o codigo.
