# Lente

**Câmara manual para Pixel.** Macro a um toque, lentes que não trocam sozinhas e foco à mão.

👉 **[Descarregar a app (APK)](https://github.com/Datharniel/lente/raw/main/dist/Lente.apk)**

Pensada para o Pixel 8a, 8 Pro e 9a. Android 10 ou mais recente.

![Imagens da interface, com cenas ilustradas em vez de fotografias](preview.png)

## Instalar

1. No telemóvel, abre a ligação acima e descarrega o ficheiro.
2. Abre-o. O Android pede para autorizares instalações a partir do browser; autoriza e volta atrás.
3. Toca em Instalar, abre a Lente e dá acesso à câmara.

## Como funciona

- **Flor**: macro. Escolhe a lente que consegue chegar mais perto, põe o foco no mínimo e acende os contornos do que está nítido. Aproxima ou afasta o telemóvel até acertar.
- **,5 / 1 / 2 / 4 ou 5**: lentes e zoom. A ultra grande angular e a teleobjetiva ficam presas à lente escolhida.
- **Régua**: arrasta para mudar o foco, o zoom, o tempo, o ISO, a compensação ou a cor. O botão Auto devolve o automático.
- **Tocar no visor**: foca uma vez nesse ponto e passa o valor para a régua.
- **Barra de cima**: luz, grelha, contornos de foco, lupa, RAW.
- **Teclas de volume**: disparam.

As fotos ficam em `DCIM/Lente`. Com zoom na ultra grande angular ou na teleobjetiva, o JPEG é recortado; o RAW fica inteiro.

Se alguma lente falhar, carrega sem largar num botão de lente: copia um diagnóstico para colar numa mensagem.

## Privacidade

A app não tem acesso à internet.

## Desenvolvimento

Java e Camera2, sem dependências. Em Ubuntu 24.04, `./test.sh` corre a interface com toques simulados e `./build.sh` compila o APK (os pacotes necessários estão no início do ficheiro).

## Licença

Feita por Daniel Andrade ([Datharniel](https://github.com/Datharniel)). [PolyForm Noncommercial 1.0.0](LICENSE).
