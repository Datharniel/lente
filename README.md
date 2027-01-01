# Lente

**Câmara manual para Pixel, de foto e vídeo.** Macro a um toque, lentes que não trocam sozinhas nas fotos e foco à mão.

👉 **[Descarregar a app (APK)](https://github.com/Datharniel/lente/raw/main/dist/Lente.apk)**

Pensada para o Pixel 8a, 8 Pro e 9a. Android 10 ou mais recente.

![Imagens da interface, com cenas ilustradas em vez de fotografias](preview.png)

[Versão de teste](https://github.com/Datharniel/lente/raw/main/dist/Lente-teste.apk): agora a 1.6.0, com panorâmicas, selfies a ,5, as fotos anteriores dentro da app e uma Limpa que mede a luz.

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
- **Modo**, ao lado do obturador:
  - **Foto**: uma foto. Prender o botão faz uma rajada, com o foco a variar um pouco se estiver manual; a miniatura fica com a mais nítida.
  - **Limpa**: junta até 12 fotos RAW numa só, com menos grão, mais detalhe e luzes que não rebentam. Demora uns segundos. Com o telemóvel pousado e pouca luz passa a **Tripé**, com exposições longas.
  - **Pano**: carrega, roda devagar para um dos lados, para cima ou para baixo, e carrega outra vez para acabar. Dá até uma volta inteira. A app segue a rotação, tira cada foto no momento certo e junta-as no fim.
  - **Pilha**: marca o ponto mais próximo e o mais distante, e a app junta até 15 fotos numa toda focada. Com o telemóvel apoiado.
- **Vídeo**, na câmara de filmar ao lado do obturador: 4K ou 1080p, a 24, 30 ou 60 fps conforme a câmara, com os mesmos controlos manuais, zoom entre lentes a gravar, pausa, estabilização e som.
- **Setas**, à direita do obturador: trocam entre a câmara de trás e a da frente. As câmaras da frente não têm ,5; por isso o ,5 das selfies usa a ultra grande angular de trás: vira o telemóvel, carrega no volume e conta três apitos.
- **Miniatura**, em baixo à esquerda: abre as fotos e os vídeos tirados com a Lente, para passar com o dedo, ampliar, partilhar ou apagar.
- **Barra de cima**: flash ou luz contínua (nas selfies, o flash é o ecrã), contornos de foco, lupa, memórias (conjuntos guardados com nome) e menu (grelha, nível, histograma, zebras, RAW, temporizador, atualizações).
- **Definições rápidas**: há um botão Lente para juntar ao painel do Android.
- **Teclas de volume**: disparam.

As fotos ficam em `DCIM/Lente`. Com zoom na ultra grande angular ou na teleobjetiva, o JPEG é recortado; o RAW fica inteiro.

Se alguma lente falhar, carrega sem largar num botão de lente: copia um diagnóstico para colar numa mensagem.

## Privacidade

A app liga-se apenas ao GitHub, para procurar e descarregar versões novas. As fotos e os vídeos nunca saem do telemóvel, e o microfone só é usado a gravar vídeo.

## Motor RAW

A Limpa trabalha com o que o sensor vê, e não com JPEGs. Tira uma foto normal, uma RAW só para medir a luz e até 12 RAW com a exposição que enche o sensor sem rebentar as luzes. Alinha-as, deixa de fora o que se mexeu e junta as amostras de cor diretamente (`RawFusion.java`); depois tira o grão que sobra, equilibra luzes e sombras e afia (`Develop.java`). Com zoom, a tremura da mão recupera detalhe entre píxeis. Se o RAW não corresponder à foto normal, fica a normal.

Com o telemóvel parado e pouca luz, a Limpa passa a **Tripé**: até 12 exposições longas, de até 4 s cada, com ISO baixo. Tocar no obturador acaba antes, com as que já houver.

Com o RAW ligado, guarda também um DNG de 16 bits já junto. Amostra RAW, no menu, prepara depois de uma Limpa uma amostra (recortes RAW e metadados, sem localização) para afinar o motor.

## Panorâmicas

O giroscópio diz para onde apontava cada foto, e as imagens acertam essa posição ao píxel, tal como a distância focal. A emenda entre duas fotos passa por onde elas mais se parecem, para não cortar pessoas ao meio, e as diferenças de luz diluem-se (`Panorama.java`). Resulta melhor ao longe: com coisas muito perto, roda à volta do telemóvel e não do corpo.

## Desenvolvimento

Java e Camera2, sem dependências. Em Ubuntu 24.04, `./test.sh` corre a interface com toques simulados e `./build.sh` compila o APK (os pacotes necessários estão no início do ficheiro).

### Publicar uma versão

`dist/latest.txt` é o que as apps instaladas consultam. Primeiro sai `dist/Lente-teste.apk`; depois de experimentada num telemóvel, passa a `dist/Lente.apk` e só então se muda o `latest.txt`.

## Licença

Feita por Daniel Andrade ([Datharniel](https://github.com/Datharniel)). [PolyForm Noncommercial 1.0.0](LICENSE).
