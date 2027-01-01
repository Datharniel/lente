# Lente

**Câmara manual para Pixel, de foto e vídeo.** Macro a um toque, lentes que não trocam sozinhas nas fotos e foco à mão.

👉 **[Descarregar a app (APK)](https://github.com/Datharniel/lente/raw/main/dist/Lente.apk)**

Pensada para o Pixel 8a, 8 Pro e 9a. Android 10 ou mais recente.

![Imagens da interface, com cenas ilustradas em vez de fotografias](preview.png)

## Instalar

1. No telemóvel, abre a ligação acima e descarrega o ficheiro.
2. Abre-o. O Android pede para autorizares instalações a partir do browser; autoriza e volta atrás.
3. Toca em Instalar, abre a Lente e dá acesso à câmara.
4. Para receberes as versões novas sem fazer nada, toca em Autoatualizar no menu da app e autoriza.

## Como funciona

- **Flor**: macro. Escolhe a lente que consegue chegar mais perto, põe o foco no mínimo e acende os contornos do que está nítido. Aproxima ou afasta o telemóvel até acertar.
- **,5 / 1 / 2 / 4 ou 5**: lentes e zoom. A ultra grande angular e a teleobjetiva ficam presas à lente escolhida.
- **Régua**: arrasta para mudar o foco, o zoom, o tempo, o ISO, a compensação ou a cor. O botão Auto devolve o automático.
- **Tocar no visor**: foca uma vez nesse ponto e passa o valor para a régua.
- **Modo**, ao lado do obturador. Toca para abrir o painel e escolher:
  - **Foto**: uma foto. Prender o botão faz uma rajada, com o foco a variar um pouco se estiver manual; a miniatura fica com a mais nítida.
  - **Retrato**: desfoca o fundo atrás de pessoas, à frente e atrás. Guarda também a foto sem desfoque. Só reconhece pessoas: um cão ou uma flor ficam como fundo.
  - **Limpa**: junta até 12 fotos RAW numa só, com menos grão, mais detalhe e luzes que não rebentam. Onde há luzes fortes, guarda em Ultra HDR: num ecrã que o mostre, acendem. Podes continuar a tirar fotos enquanto as anteriores se juntam (o anel na miniatura diz quantas faltam). Com o telemóvel pousado e pouca luz passa a **Tripé**, com exposições longas.
  - **Pano**: carrega, roda devagar para um dos lados, para cima ou para baixo, e carrega outra vez para acabar. Dá até uma volta inteira. A app segue a rotação, tira cada foto no momento certo e junta-as no fim.
  - **Pilha**: marca o ponto mais próximo e o mais distante, e a app junta até 15 focos numa foto toda nítida, em RAW quando a lente o dá. Com o telemóvel apoiado.
  - **Arrasto**: água de seda e pessoas que desaparecem, à mão e de dia; à noite, rasto das luzes que passam. Carrega, segura firme e carrega para acabar (até 12 segundos).
  - **Estrelas**: com o telemóvel num tripé, junta dois minutos de céu a compensar a rotação da Terra, e deixa o chão parado. Carregar outra vez acaba antes.
  - **Dupla**: dupla exposição. A primeira foto fica por cima do visor, para acertares a segunda.
- **Efeito**, no último separador da régua: arrasta para escolher e vê logo no visor. Película, diapositivo, cinema, desbotada, instantânea, P&B, noir, sépia, cianotipia, infravermelho, néon, concerto, VHS, miniatura, espelho, BD, lápis e pulgas. Funciona em todos os modos de fotografia (a rajada e o vídeo ficam de fora). A foto original também se guarda; para ficar só a do efeito, desliga Original no menu.
- **Pulgas**: pinta de cor viva os pontos pequenos e escuros, e deixa em paz os pelos. Resulta em macro, com luz, em pelo claro, na pele ou num papel branco. Em pelo escuro não há contraste que chegue.
- **Vídeo**, na câmara de filmar ao lado do obturador: 4K ou 1080p, a 24, 30 ou 60 fps conforme a câmara, com os mesmos controlos manuais, zoom entre lentes a gravar, pausa, estabilização e som. O botão da qualidade abre o painel com **câmara lenta** (120 ou 240 fps), **time-lapse** (5 a 120 vezes mais depressa) e **10 bits** (HDR em HLG), se a câmara os der.
- **Setas**, à direita do obturador: trocam entre a câmara de trás e a da frente. Nas selfies, o ,8 é o mais aberto que a câmara da frente dá.
- **Miniatura**, em baixo à esquerda: abre as fotos e os vídeos tirados com a Lente, para passar com o dedo, ampliar, partilhar, apagar ou **editar**: efeitos com a força que quiseres, cortar, endireitar, rodar, luz, contraste, sombras, claros, cor e calor. Uma panorâmica também se enrola num mini planeta. Guarda sempre uma cópia.
- **Barra de cima**: flash ou luz contínua (nas selfies, o flash é o ecrã), contornos de foco, lupa, memórias (conjuntos guardados com nome) e menu (grelha, nível, histograma, zebras, RAW, temporizador, formato 4:3, 16:9 ou quadrado, localização, atualizações).
- **Definições rápidas**: há um botão Lente para juntar ao painel do Android.
- **Atalhos**: prender o ícone da app no ecrã inicial abre logo em Selfie, Macro, Vídeo ou Retrato.
- **Teclas de volume**: disparam.

As fotos ficam em `DCIM/Lente`. Com zoom na ultra grande angular ou na teleobjetiva, o JPEG é recortado; o RAW fica inteiro.

Se alguma lente falhar, carrega sem largar num botão de lente: copia um diagnóstico para colar numa mensagem.

## Privacidade

A app liga-se apenas ao GitHub, para procurar e descarregar versões novas. As fotos e os vídeos nunca saem do telemóvel, e o microfone só é usado a gravar vídeo. O reconhecimento de pessoas do Retrato corre no próprio telemóvel.

A localização vem desligada. Se a ligares no menu, fica escrita dentro das fotos que tirares, e quem receber uma dessas fotos consegue vê-la. A app não a usa para mais nada, e as amostras RAW nunca a levam.

## Motor RAW

A Limpa trabalha com o que o sensor vê, e não com JPEGs. Tira uma foto normal, uma RAW só para medir a luz e até 12 RAW com a exposição que enche o sensor sem rebentar as luzes. Alinha-as, deixa de fora o que se mexeu e junta as amostras de cor diretamente (`RawFusion.java`); depois tira o grão que sobra, equilibra luzes e sombras e afia (`Develop.java`). Com zoom, a tremura da mão recupera detalhe entre píxeis. Se o RAW não corresponder à foto normal, fica a normal.

Com o telemóvel parado e pouca luz, a Limpa passa a **Tripé**: até 12 exposições longas, de até 4 s cada, com ISO baixo. Tocar no obturador acaba antes, com as que já houver.

Com o RAW ligado, guarda também um DNG de 16 bits já junto. Amostra RAW, no menu, prepara depois de uma Limpa uma amostra (recortes RAW e metadados, sem localização) para afinar o motor.

As contas mais pesadas estão em C (`native/lente.c`), com uma versão em Java de reserva que dá a mesma fotografia. A biblioteca confirma o tamanho de tudo o que recebe; `native/fuzz.sh` atira-lhe centenas de milhares de chamadas ao acaso à procura de um acesso fora do sítio.

## Efeitos

Cada efeito é uma receita de cor que vira uma tabela de 32×32×32, mais o que depende do sítio: grão, halos, vinheta, desfoque, traço (`Effects.java`). A fotografia faz-se em tamanho inteiro com essas contas; no visor, um shader faz as mesmas (`Shade.java`), e `tools/visor.py` confirma que os dois dão a mesma imagem. Antes do Android 13 o visor mostra só as cores, aproximadas.

## Panorâmicas

O giroscópio diz para onde apontava cada foto, e as imagens acertam essa posição ao píxel, tal como a distância focal. A emenda entre duas fotos passa por onde elas mais se parecem, para não cortar pessoas ao meio, e as diferenças de luz diluem-se (`Panorama.java`). Resulta melhor ao longe: com coisas muito perto, roda à volta do telemóvel e não do corpo.

## Desenvolvimento

Java e Camera2, sem dependências. Em Ubuntu 24.04, `./test.sh` corre a interface com toques simulados, os motores com cenas de resultado conhecido e a app inteira num telemóvel de faz de conta que falha de propósito (`test/sim`); `./build.sh` compila o APK (os pacotes necessários estão no início do ficheiro).

### Publicar uma versão

`dist/latest.txt` é o que as apps instaladas consultam. Primeiro sai `dist/Lente-teste.apk`; depois de experimentada num telemóvel, passa a `dist/Lente.apk` e só então se muda o `latest.txt`.

## Licença

Feita por Daniel Andrade ([Datharniel](https://github.com/Datharniel)). [PolyForm Noncommercial 1.0.0](LICENSE).

O modelo que reconhece pessoas (`res/raw/person.bin`) é o [MediaPipe Selfie Segmentation](https://www.npmjs.com/package/@mediapipe/selfie_segmentation), da Google, com licença [Apache 2.0](third_party/mediapipe/LICENSE). Só mudou o formato do ficheiro (`tools/model.py`).
