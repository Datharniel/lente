# Lente

**Câmara manual para Pixel.** Macro a um toque, lentes que não trocam sozinhas e foco à mão.

👉 **[Descarregar a app (APK)](https://github.com/Datharniel/lente/raw/main/dist/Lente.apk)**

Pensada para o Pixel 8a, 8 Pro e 9a. Android 10 ou mais recente.

![Imagens da interface, com cenas ilustradas em vez de fotografias](preview.png)

Versão de teste 1.1.0, com pilha de foco, foto limpa, rajada, memórias, histograma, zebras, nível e atualização automática: [Lente-teste.apk](https://github.com/Datharniel/lente/raw/main/dist/Lente-teste.apk). Usa a internet só para ver no GitHub se há versão nova e descarregá-la.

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

A versão 1.0.0 não tem acesso à internet. A partir da 1.1.0, a app liga-se apenas ao GitHub, para procurar e descarregar versões novas. As fotos nunca saem do telemóvel.

## Desenvolvimento

Java e Camera2, sem dependências. Em Ubuntu 24.04, `./test.sh` corre a interface com toques simulados e `./build.sh` compila o APK (os pacotes necessários estão no início do ficheiro).

### Publicar uma versão

`dist/latest.txt` é o que as apps instaladas consultam. Primeiro sai `dist/Lente-teste.apk`; depois de experimentada num telemóvel, passa a `dist/Lente.apk` e só então se muda o `latest.txt`.

## Licença

Feita por Daniel Andrade ([Datharniel](https://github.com/Datharniel)). [PolyForm Noncommercial 1.0.0](LICENSE).
