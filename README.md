# Gravador Borba - Android

App pessoal para gravar automaticamente:

- ligação normal do telefone
- ligação de voz do WhatsApp e WhatsApp Business

Ele salva em `.m4a`, mostra a lista no app, toca, compartilha e apaga.

## A verdade sobre o Android atual

Desde o Android 9/10, app comum não tem acesso ao áudio interno da ligação
(`VOICE_CALL` é só para app do sistema). Por isso este app usa o mesmo caminho
dos gravadores conhecidos:

1. Serviço de Acessibilidade detecta a ligação.
2. Grava pelo microfone com a fonte `VOICE_RECOGNITION`.
3. Liga o viva-voz automaticamente para o microfone captar o outro lado.

Resultado depende do aparelho. Em alguns modelos sai os dois lados bem,
em outros o outro lado sai baixo, e com fone Bluetooth normalmente só sai
a sua voz.

Este app não vai para a Google Play usando Acessibilidade para gravar
ligação. É para instalar direto (APK) no seu aparelho.

## Como compilar

1. Abra a pasta no Android Studio.
2. Espere o Gradle sincronizar e baixar as dependências.
3. Conecte o celular com depuração USB ou use Build > Build APK(s).
4. Instale e abra o Gravador Borba.

Se o Android Studio pedir para criar/atualizar o Gradle Wrapper, aceite.

## Configuração no celular, nesta ordem

1. Botão 1: permitir microfone, telefone e notificações.
2. Botão 2: Acessibilidade > Apps instalados > Gravador Borba (ligações) > Ligar.
   No Android 13+, se aparecer "configuração restrita", vá em
   Configurações > Apps > Gravador Borba > menu de três pontos >
   Permitir configurações restritas, depois volte na Acessibilidade.
3. Botão 3: permitir aparecer sobre outros apps.
4. Botão 4: ignorar otimização de bateria.
5. Deixe ligados: gravar normal, gravar WhatsApp e viva-voz automático.
6. Fonte de áudio: comece em `VOICE_RECOGNITION`.

## Teste certo

Faça nesta ordem, 20 segundos cada, falando os dois lados:

1. Ligação normal.
2. Ligação do WhatsApp.
3. Abra o app e ouça os arquivos `Ligacao_...m4a` e `WhatsApp_...m4a`.

Se só sair a sua voz ou o outro lado sair muito baixo:

1. Troque a fonte para `MIC`, teste os dois de novo.
2. Troque para `VOICE_COMMUNICATION`, teste os dois de novo.
3. Anote qual fonte funcionou em cada tipo de ligação.

Não teste com fone Bluetooth na primeira vez.

## Onde ficam os arquivos

`Android/data/com.borba.gravador/files/Music/Gravacoes/`

Também dá para compartilhar direto pela lista do app.

## Limites conhecidos

- Não grava com o celular desligado, sem bateria ou com o app forçado a parar.
- Alguns fabricantes matam o serviço se a bateria estiver otimizada.
- Ligação do WhatsApp pode começar a gravar já no toque/chamada.
- Se você desligar o viva-voz no meio, o outro lado pode sumir.
- Não tem transcrição, nuvem nem backup automático.

## Uso

Grave só ligação da qual você participa. Não instale escondido no celular
de outra pessoa e não divulgue gravação de conversa privada sem necessidade.

## v1.1

Correções depois do primeiro teste real:

1. A gravação agora só começa dentro do serviço em primeiro plano,
   depois que ele sobe. Na v1 ela começava antes, no serviço de
   acessibilidade, e o Android entregava silêncio durante a chamada
   (só captava o ambiente depois de desligar).
2. A parada da ligação normal ganhou um monitor que confere o estado
   da chamada a cada 700ms. Na v1, se o aviso de fim de ligação não
   chegasse, gravava o ambiente por minutos.
3. Arquivo que não finaliza é apagado em vez de ficar na lista dando
   erro `prepared failed`.
4. A tela mostra há quanto tempo está gravando e o arquivo em
   gravação não pode ser tocado antes de parar.

Teste da v1.1: deixe a fonte em `VOICE_RECOGNITION`, faça uma ligação
normal de 20 segundos no viva-voz falando os dois lados, desligue,
espere 5 segundos e ouça. O arquivo tem que ter uns 300 KB e parar
sozinho. Depois repita no WhatsApp.

## v1.2

No teste da v1.1 a voz do usuario gravou, mas a do outro lado nao:
o viva-voz automatico nao ligou. Pedir o alto-falante pelo
AudioManager e ignorado na ligacao normal, porque quem controla a
chamada e o app de telefone.

Correcoes:

1. A acessibilidade agora le a tela da ligacao so pra achar o botao
   de viva-voz/alto-falante e clica nele, igual ao dedo.
2. O volume da chamada vai pro maximo durante a gravacao (e volta
   ao normal no fim), pro microfone captar melhor o outro lado.
3. A tela do app mostra o estado do viva-voz (ligado, cliquei no
   botao, botao nao encontrado...), pra diagnosticar o teste.

Depois de instalar a v1.2, desliga e liga a acessibilidade de novo
(Configuracoes > Acessibilidade > Gravador Borba), porque ela ganhou
a permissao de ler a tela da ligacao. Teste: ligacao normal de 20
segundos com o celular na mesa, sem encostar no ouvido. O viva-voz
tem que ligar sozinho em poucos segundos.

## v1.2.1

Player com barra de tempo: ao tocar em Ouvir, aparece embaixo da
gravacao a barra arrastavel pra puxar pra frente ou pra tras,
tempo atual/total, botao Pausar/Continuar e pular -10s/+10s.

## v1.2.2

Assinatura fixa do APK. Antes cada compilacao no GitHub Actions
assinava com uma chave de debug nova, entao o Android recusava
instalar a versao nova por cima e tinha que desinstalar tudo.

Agora a chave fica nos Secrets do repositorio (KEYSTORE_BASE64,
KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD) e o workflow compila
assembleRelease assinado sempre com a mesma chave. A primeira
instalacao assinada ainda exige desinstalar a antiga uma ultima
vez; depois disso atualiza por cima, mantendo permissoes,
acessibilidade e gravacoes.

## v1.2.3

Teste da v1.2.2: so gravou a voz do usuario. Duas correcoes:

1. Fonte de audio padrao vira MIC. VOICE_RECOGNITION usa
   cancelamento de eco, que apaga a voz do outro lado saindo do
   alto-falante. MIC capta o som da sala, dos dois lados.
2. Clique no viva-voz mais forte: alterna clique de acessibilidade
   com toque na tela igual ao dedo, reconhece mais rotulos de botao
   (inclusive saida de audio) e tenta por mais tempo. Se nao achar
   o botao, a tela do app lista os botoes que existem na tela da
   ligacao, pra identificar o nome certo no aparelho.

## v1.3

O aparelho tem gravador de ligacao nativo, escondido no menu Mais
da tela de chamada e so funciona depois de atender.

Agora a acessibilidade automatiza isso: na ligacao normal ela
procura o botao Gravar, se nao estiver na frente clica em Mais e
depois em Gravar. Assim grava os dois lados por dentro, sem
viva-voz. A gravacao fica no app Telefone do celular, nao na
lista do Gravador Borba.

Se nao conseguir clicar em 30 segundos, volta pro plano anterior:
microfone com fonte MIC + viva-voz automatico. WhatsApp continua
nesse plano, porque gravador nativo nao grava WhatsApp.

## v1.4

Na ligacao normal o app vira automacao do gravador original do
celular: clica Mais > Gravar sozinho depois que atende.

E a gravacao feita pelo nativo aparece na lista do Gravador
Borba: ao desligar (e ao abrir o app) ele procura o arquivo onde
o fabricante salva (Recordings/Call, Recordings/Call recordings,
MIUI/sound_recorder/call_rec, etc., via MediaStore e pastas
conhecidas) e copia pra pasta do app com nome Ligacao-nativo_...

Precisa da permissao nova de audios do celular (botao 1), senao
ele nao consegue enxergar o arquivo do gravador nativo.
Importa as dos ultimos 30 dias, sem repetir as ja importadas.
