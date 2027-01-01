package io.github.datharniel.lente;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;

/**
 * Ultra HDR: uma fotografia JPEG normal com um mapa de ganho atrás. Quem não conhece o formato vê a fotografia de sempre;
 * um ecrã HDR usa o mapa para acender as luzes. Formato Ultra HDR 1.0 (XMP com GContainer) e índice MPF.
 */
final class GainMap {
    private GainMap() {}

    private static final String NS = "http://ns.adobe.com/xap/1.0/\0";

    /** photo e map são JPEG; max = stops a que corresponde o branco do mapa. */
    static byte[] attach(byte[] photo, byte[] map, float max) throws IOException {
        String m = String.format(Locale.ROOT, "%.4f", max);
        byte[] back = insert(map, 2, segment(0xE1, (NS + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Lente\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
                + "<rdf:Description rdf:about=\"\" xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\" hdrgm:Version=\"1.0\" hdrgm:GainMapMin=\"0.0\" hdrgm:GainMapMax=\"" + m
                + "\" hdrgm:Gamma=\"1.0\" hdrgm:OffsetSDR=\"0.015625\" hdrgm:OffsetHDR=\"0.015625\" hdrgm:HDRCapacityMin=\"0.0\" hdrgm:HDRCapacityMax=\"" + m
                + "\" hdrgm:BaseRenditionIsHDR=\"False\"/></rdf:RDF></x:xmpmeta>").getBytes("UTF-8")));
        byte[] xmp = segment(0xE1, (NS + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Lente\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
                + "<rdf:Description rdf:about=\"\" xmlns:Container=\"http://ns.google.com/photos/1.0/container/\" xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\" xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\" hdrgm:Version=\"1.0\">"
                + "<Container:Directory><rdf:Seq><rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Semantic=\"Primary\" Item:Mime=\"image/jpeg\"/></rdf:li>"
                + "<rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Semantic=\"GainMap\" Item:Mime=\"image/jpeg\" Item:Length=\"" + back.length + "\"/></rdf:li></rdf:Seq></Container:Directory>"
                + "</rdf:Description></rdf:RDF></x:xmpmeta>").getBytes("UTF-8"));
        // Depois do EXIF, que tem de ser o primeiro.
        int at = exifEnd(photo), mpf = 2 + 2 + 4 + 8 + 2 + 3 * 12 + 4 + 32, whole = photo.length + xmp.length + mpf, header = at + xmp.length + 8;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0xFF); o.write(0xE2); two(o, mpf - 2);
        o.write(new byte[]{'M', 'P', 'F', 0, 'M', 'M', 0, 42}); four(o, 8);
        two(o, 3);
        two(o, 0xB000); two(o, 7); four(o, 4); o.write(new byte[]{'0', '1', '0', '0'});
        two(o, 0xB001); two(o, 4); four(o, 1); four(o, 2);
        two(o, 0xB002); two(o, 7); four(o, 32); four(o, 8 + 2 + 3 * 12 + 4);
        four(o, 0);
        four(o, 0x030000); four(o, whole); four(o, 0); four(o, 0);
        four(o, 0); four(o, back.length); four(o, whole - header); four(o, 0);
        byte[] index = o.toByteArray();
        if (index.length != mpf) throw new IOException("índice com " + index.length + " bytes");
        o.reset();
        o.write(photo, 0, at); o.write(xmp); o.write(index); o.write(photo, at, photo.length - at); o.write(back);
        return o.toByteArray();
    }

    /** Onde acaba o segmento EXIF, ou logo a seguir ao início se não houver. */
    private static int exifEnd(byte[] j) throws IOException {
        if (j.length < 4 || (j[0] & 255) != 0xFF || (j[1] & 255) != 0xD8) throw new IOException("não é JPEG");
        int i = 2, end = 2;
        while (i + 4 < j.length && (j[i] & 255) == 0xFF && ((j[i + 1] & 255) == 0xE0 || (j[i + 1] & 255) == 0xE1)) {
            int n = ((j[i + 2] & 255) << 8 | j[i + 3] & 255) + 2;
            if (i + n > j.length) break;
            i += n;
            end = i;
        }
        return end;
    }

    /**
     * A mesma fotografia sem nada escrito nela: sem sítio, sem data, sem marca. Deita fora todos os segmentos de aplicação
     * (menos o perfil de cor e o da Adobe, que dizem como ler as cores), os comentários e o que vier depois do fim.
     */
    static byte[] bare(byte[] j) throws IOException {
        if (j.length < 4 || (j[0] & 255) != 0xFF || (j[1] & 255) != 0xD8) throw new IOException("não é JPEG");
        ByteArrayOutputStream o = new ByteArrayOutputStream(j.length);
        o.write(j, 0, 2);
        int i = 2;
        while (i + 4 <= j.length) {
            if ((j[i] & 255) != 0xFF) throw new IOException("JPEG estragado");
            int m = j[i + 1] & 255;
            if (m == 0xFF) { i++; continue; }
            int n = ((j[i + 2] & 255) << 8 | j[i + 3] & 255) + 2;
            if (i + n > j.length) throw new IOException("JPEG cortado");
            boolean icc = m == 0xE2 && n > 14 && j[i + 4] == 'I' && j[i + 5] == 'C' && j[i + 6] == 'C';
            if (m < 0xE0 || m > 0xEF && m != 0xFE || icc || m == 0xEE) o.write(j, i, n);
            i += n;
            if (m == 0xDA) {   // a imagem, até ao marcador de fim
                int at = i;
                while (i + 1 < j.length && !((j[i] & 255) == 0xFF && (j[i + 1] & 255) == 0xD9)) i++;
                o.write(j, at, Math.min(j.length, i + 2) - at);
                return o.toByteArray();
            }
        }
        throw new IOException("JPEG sem imagem");
    }

    private static byte[] segment(int marker, byte[] data) throws IOException {
        if (data.length > 65533) throw new IOException("segmento grande demais");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0xFF); o.write(marker); two(o, data.length + 2); o.write(data);
        return o.toByteArray();
    }

    private static byte[] insert(byte[] a, int at, byte[] b) {
        byte[] o = new byte[a.length + b.length];
        System.arraycopy(a, 0, o, 0, at); System.arraycopy(b, 0, o, at, b.length); System.arraycopy(a, at, o, at + b.length, a.length - at);
        return o;
    }

    private static void two(ByteArrayOutputStream o, int v) { o.write(v >> 8); o.write(v); }
    private static void four(ByteArrayOutputStream o, int v) { two(o, v >>> 16); two(o, v); }
}
