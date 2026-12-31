#!/usr/bin/env bash
# Corre a interface real em Java2D e grava imagens em build/ui.
set -euo pipefail
cd "$(dirname "$0")"; rm -rf build/test; mkdir -p build/test
S=src/io/github/datharniel/lente
javac -nowarn -encoding UTF-8 -d build/test $(find test -name '*.java') $S/{Hud,Settings,Optics,Lens,Peaking,Analysis,Fusion,RawFusion,Develop,Dng}.java
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.UiTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.FusionTest
java -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -cp build/test io.github.datharniel.lente.RawFusionTest
