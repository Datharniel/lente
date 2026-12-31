package io.github.datharniel.lente;

/** Uma câmara física traseira e o que ela consegue fazer. */
final class Lens {
    /** null = câmara principal, usada pela câmara lógica com o zoom do sistema. */
    String physicalId;
    /** Câmara lógica a abrir para usar esta lente. */
    String cameraId;
    boolean front, flash;
    /** Ampliação face à principal (0,5 / 1 / 5...). */
    float ratio = 1;
    float focalMm, sensorWidthMm;
    /** Dioptrias à distância mínima; 0 = foco fixo. */
    float minFocus;
    boolean focusCalibrated;
    /** Profundidade de campo aproximada, em dioptrias: o passo entre fotos de uma pilha. */
    float depth = 0.4f;
    int isoMin = 50, isoMax = 3200;
    long timeMin = 20000L, timeMax = 1000000000L;
    int evMin, evMax;
    float evStep = 1 / 3f;
    /** Zoom total mínimo e máximo sem trocar de lente. */
    float zoomMin = 1, zoomMax = 8;
    boolean raw, manualExposure = true;

    boolean isMain() { return physicalId == null; }

    static Lens bestMacro(java.util.List<Lens> lenses) {
        Lens best = null;
        double w = Double.MAX_VALUE;
        for (Lens l : lenses) {
            if (l.front) continue;
            double x = Optics.closestSubjectWidth(l.sensorWidthMm, l.focalMm, l.minFocus);
            if (x < w) { w = x; best = l; }
        }
        return best;
    }
}
