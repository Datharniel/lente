#!/usr/bin/env bash
# Corre a interface real em Java2D e grava imagens em build/ui.
set -euo pipefail
cd "$(dirname "$0")"; rm -rf build/test; mkdir -p build/test
S=src/io/github/datharniel/lente
# O Android recusa ficheiros temporários com prefixo de menos de três letras.
if grep -rnE 'createTempFile\("[^"]{0,2}"' src; then echo 'prefixo curto demais'; exit 1; fi
javac -nowarn -encoding UTF-8 -d build/test $(find test/io test/shim -name '*.java') $S/{Hud,Viewer,Settings,Optics,Lens,Peaking,Analysis,Fusion,Panorama,Sweep,Native,RawFusion,Develop,Dng,GainMap,Trail,Stars,Net,Portrait,Edit,Editor,Effects,Shade,Pixels}.java
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.UiTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.EditorTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.EditTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.FusionTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.RawFusionTest
# O motor outra vez com as contas em C, e as duas versões comparadas.
native/host.sh
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -Djava.library.path=build/native -cp build/test io.github.datharniel.lente.RawFusionTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -Djava.library.path=build/native -Xcheck:jni -cp build/test io.github.datharniel.lente.NativeTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -Xmx2g -cp build/test io.github.datharniel.lente.PanoramaTest
for t in EffectsTest ShootTest HdrTest TrailTest StarsTest NetTest PortraitTest; do
  java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -Xmx3g -Djava.library.path=build/native -cp build/test io.github.datharniel.lente.$t
done
# Chamadas à toa ao código em C, com um compilador que apanha qualquer leitura ou escrita fora do sítio.
native/fuzz.sh 20000
# A app inteira, do botão ao ficheiro, num telemóvel de faz de conta: todos os modos, falhas da câmara e interrupções.
test/sim/build.sh
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -Xmx3g -Djava.library.path=build/native -cp build/sim/classes:build/sim/mock.jar io.github.datharniel.lente.SimTest
