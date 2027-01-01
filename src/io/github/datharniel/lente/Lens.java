package io.github.datharniel.lente;

/** Uma câmara e o que ela consegue fazer. */
final class Lens implements Cloneable {
    /** null = câmara principal, usada pela câmara lógica com o zoom do sistema. */
    String physicalId;
    /** Câmara lógica a abrir para usar esta lente. */
    String cameraId;
    boolean front, flash;
    /** Ampliação face à principal (0,5 / 1 / 5...). */
    float ratio = 1;
    /** Ampliação desta câmara quando o zoom do sistema está em 1. */
    float unit = 1;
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
    /** Em vídeo o zoom é todo do sistema, para se poder atravessar as lentes a gravar. */
    Lens video;
    /** {largura, altura, fps} que esta câmara grava. */
    final java.util.List<int[]> videoModes = new java.util.ArrayList<int[]>();
    /** O mesmo, para câmara lenta: 120 ou 240 fps. */
    final java.util.List<int[]> fastModes = new java.util.ArrayList<int[]>();
    /** Grava vídeo de 10 bits (HLG). */
    boolean tenBit;

    Lens forVideo(float zoomMin, float zoomMax) {
        try {
            Lens l = (Lens) clone();
            l.zoomMin = zoomMin; l.zoomMax = zoomMax;
            return video = l;
        } catch (CloneNotSupportedException e) { throw new IllegalStateException(e); }
    }

    private Lens slow;
    /** A mesma, para câmara lenta: sem passar para a lente mais aberta. */
    Lens slow() {
        if (slow == null) try { slow = (Lens) clone(); slow.zoomMin = Math.max(zoomMin, unit); slow.slow = slow; } catch (CloneNotSupportedException e) { throw new IllegalStateException(e); }
        return slow;
    }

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
