# Dantas RC — primeira versão

Aplicativo Android nativo para ler controles Bluetooth reconhecidos pelo Android e enviar comandos UDP à ESP32.

## Configuração de comunicação
- Wi-Fi criado pela ESP32: `DANTAS_RC`
- Senha: `dantasrc26`
- IP padrão: `192.168.4.1`
- UDP: porta `4210`
- Pacote: `DRC1,x,y,rx,ry,lt,rt,buttons,emergency`
- Frequência: 20 pacotes/segundo
- Valores dos eixos: -1000 a 1000; gatilhos: 0 a 1000; emergência: 1 = ativa.

## Teste inicial
1. Grave `esp32/DantasRC_ESP32_Test.ino` na ESP32 usando Arduino IDE.
2. Ligue a ESP32 e conecte o Android à rede `DANTAS_RC` (senha `dantasrc26`). Se o Android avisar que a rede não tem internet, escolha permanecer conectado.
3. Abra Dantas RC. Conecte o controle Bluetooth ao Android antes de abrir o app.
4. Mova os analógicos e confira os valores na tela. A emergência começa ativa.
5. Inicie a transmissão. No Monitor Serial da ESP32 devem aparecer os valores recebidos.
6. Não conecte motor nem servo nesta etapa: este firmware é apenas receptor de teste.

## Criar o APK
O ambiente de geração não inclui Android SDK/Gradle, então o APK não foi compilado aqui. O projeto inclui GitHub Actions:
1. Crie um repositório GitHub vazio e envie o conteúdo desta pasta.
2. Abra a aba **Actions** e execute **Build Dantas RC APK** (ou faça push na branch main).
3. Baixe o artefato `DantasRC-debug-apk`; dentro dele estará `app-debug.apk`.

## Limitações conhecidas desta primeira versão
- A leitura de eixos usa os eixos Android padrão X/Y e gatilhos LTRIGGER/RTRIGGER (com BRAKE/GAS como alternativa). Alguns controles podem exigir remapeamento depois do teste.
- Os botões são enviados como máscara de bits.
- UDP não confirma que a ESP32 recebeu cada pacote; o watchdog no firmware coloca os valores de saída em zero após 300 ms sem pacote.
- Ainda não há acionamento físico do TB6612FNG/SG90. Os pinos e a alimentação precisam ser confirmados antes do firmware de movimento.
- A interface mostra o nome do controle detectado pelo Android; o sistema operacional é responsável pelo pareamento Bluetooth.
