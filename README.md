# Tempo Certo para Android

App nativo Android (Kotlin), sem dependencias externas.
Mesma ideia da versao iOS, mas no Android instala direto pelo APK,
sem expirar e sem loja.

## O que tem
- Grafico de barras de chuva mm por hora nas proximas 24h (consenso)
- Janela de chuva e maior janela seca
- Resumo hoje/amanha com mediana, faixa entre modelos e confianca
- Proximos 14 dias + detalhe por fonte hora a hora
- Fontes gratis: ECMWF, GFS/NOAA, ICON/DWD via Open-Meteo + CPTEC/INPE
- Alertas INMET filtrados pela cidade/regiao + avisos de rajada,
  pico de mm/h, acumulado e trovoada
- GPS, busca de cidade e favoritos
- Notificacoes: 1h antes da chuva, 2h antes do pico, tempo severo,
  resumo as 7h; atualizacao em segundo plano a cada 6 horas
- Widget de tela inicial com chuva das proximas 6h e total do dia
- Atalhos Google Clima, Climatempo, MetSul e INMET

## Gerar o APK
Ver INSTALACAO.md. Resumo: GitHub Actions compila gratis em maquina
Linux e entrega o APK; ou abrir no Android Studio no Windows.
