package ec.edu.espe.alertaquito.utils;

import ec.edu.espe.alertaquito.exception.ReglaNegocioException;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Quita de las fotos los metadatos sensibles (EXIF, XMP, IPTC, comentarios, fecha de captura, modelo de cámara,
 * y sobre todo las coordenadas GPS) ANTES de guardarlas en disco.
 *
 * <p>No se pierde la ubicación del incidente: esa se guarda aparte, en la tabla UBICACION, y solo la ven el dueño
 * del reporte, el funcionario de la entidad competente y el administrador. Lo que se elimina es lo que viaja
 * <em>dentro</em> del archivo de imagen, que podría revelar dónde vive o dónde estuvo la persona.</p>
 *
 * <p>Trabaja sobre los bytes sin recodificar la imagen (no pierde calidad). Para JPEG conserva únicamente la
 * orientación (si no, las fotos tomadas con el celular saldrían giradas). Si el archivo no es una imagen
 * válida del tipo declarado, lo rechaza.</p>
 */
public final class LimpiadorMetadatos {

    private static final Set<String> PNG_ELIMINAR = Set.of("tEXt", "zTXt", "iTXt", "eXIf", "tIME");
    private static final Set<String> WEBP_ELIMINAR = Set.of("EXIF", "XMP ");
    private static final byte[] PNG_FIRMA = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final String ERROR = "El archivo no es una imagen válida.";

    private LimpiadorMetadatos() {
    }

    public static byte[] limpiar(byte[] datos, String contentType) {
        if (datos == null || contentType == null) {
            throw new ReglaNegocioException(ERROR);
        }
        try {
            return switch (contentType) {
                case "image/jpeg" -> limpiarJpeg(datos);
                case "image/png" -> limpiarPng(datos);
                case "image/webp" -> limpiarWebp(datos);
                default -> throw new ReglaNegocioException("La evidencia debe ser una imagen JPG, PNG o WEBP.");
            };
        } catch (IndexOutOfBoundsException e) {
            throw new ReglaNegocioException(ERROR);
        }
    }

    // ------------------------------------------------------------------ JPEG

    private static byte[] limpiarJpeg(byte[] d) {
        if (d.length < 4 || u8(d, 0) != 0xFF || u8(d, 1) != 0xD8) {
            throw new ReglaNegocioException(ERROR);
        }
        ByteArrayOutputStream salida = new ByteArrayOutputStream(d.length);
        ByteArrayOutputStream segmentos = new ByteArrayOutputStream();
        int orientacion = 1;
        boolean completo = false;
        int pos = 2;
        while (pos < d.length) {
            if (u8(d, pos) != 0xFF) {
                throw new ReglaNegocioException(ERROR);
            }
            while (pos + 1 < d.length && u8(d, pos + 1) == 0xFF) {
                pos++;                                       // bytes de relleno
            }
            int marcador = u8(d, pos + 1);
            if (marcador == 0xD9) {                          // EOI: fin de la imagen
                segmentos.write(0xFF);
                segmentos.write(0xD9);
                completo = true;
                break;
            }
            if (marcador == 0xDA) {                          // SOS: de aquí al final van los datos de la imagen
                segmentos.write(d, pos, d.length - pos);
                completo = true;
                break;
            }
            if (marcador == 0x01 || (marcador >= 0xD0 && marcador <= 0xD8)) {   // marcadores sin longitud
                segmentos.write(d, pos, 2);
                pos += 2;
                continue;
            }
            int longitud = (u8(d, pos + 2) << 8) | u8(d, pos + 3);
            if (longitud < 2 || pos + 2 + longitud > d.length) {
                throw new ReglaNegocioException(ERROR);
            }
            if (marcador == 0xE1 && esExif(d, pos + 4, longitud - 2)) {
                orientacion = leerOrientacion(d, pos + 4 + 6, longitud - 2 - 6);
            }
            if (conservarSegmentoJpeg(marcador)) {
                segmentos.write(d, pos, 2 + longitud);
            }
            pos += 2 + longitud;
        }
        if (!completo) {
            throw new ReglaNegocioException(ERROR);
        }
        salida.write(0xFF);
        salida.write(0xD8);
        if (orientacion >= 2 && orientacion <= 8) {
            salida.writeBytes(exifSoloOrientacion(orientacion));
        }
        salida.writeBytes(segmentos.toByteArray());
        return salida.toByteArray();
    }

    /** Se descartan EXIF/XMP (APP1), IPTC y demás APPn (APP3 a APP13, APP15) y los comentarios. */
    private static boolean conservarSegmentoJpeg(int marcador) {
        if (marcador == 0xE1 || marcador == 0xFE) {
            return false;
        }
        return !((marcador >= 0xE3 && marcador <= 0xED) || marcador == 0xEF);
    }

    private static boolean esExif(byte[] d, int inicio, int largo) {
        return largo >= 6 && d[inicio] == 'E' && d[inicio + 1] == 'x' && d[inicio + 2] == 'i'
                && d[inicio + 3] == 'f' && d[inicio + 4] == 0 && d[inicio + 5] == 0;
    }

    /** Lee solo la etiqueta 0x0112 (orientación) del primer directorio TIFF; 1 si no existe o no se entiende. */
    private static int leerOrientacion(byte[] d, int tiff, int largo) {
        try {
            if (largo < 8) {
                return 1;
            }
            boolean little = d[tiff] == 'I' && d[tiff + 1] == 'I';
            boolean big = d[tiff] == 'M' && d[tiff + 1] == 'M';
            if (!little && !big) {
                return 1;
            }
            int ifd = (int) entero(d, tiff + 4, 4, little);
            if (ifd < 8 || ifd + 2 > largo) {
                return 1;
            }
            int entradas = (int) entero(d, tiff + ifd, 2, little);
            for (int i = 0; i < entradas; i++) {
                int e = tiff + ifd + 2 + i * 12;
                if (e + 12 > tiff + largo) {
                    return 1;
                }
                if (entero(d, e, 2, little) == 0x0112) {
                    int valor = (int) entero(d, e + 8, 2, little);
                    return valor >= 1 && valor <= 8 ? valor : 1;
                }
            }
        } catch (IndexOutOfBoundsException e) {
            return 1;
        }
        return 1;
    }

    /** Segmento APP1 mínimo con solo la orientación (big-endian, un directorio, una entrada). */
    private static byte[] exifSoloOrientacion(int orientacion) {
        return new byte[]{
                (byte) 0xFF, (byte) 0xE1, 0x00, 0x22,
                'E', 'x', 'i', 'f', 0, 0,
                'M', 'M', 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
                0x00, 0x01,
                0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, (byte) orientacion, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00};
    }

    // ------------------------------------------------------------------ PNG

    private static byte[] limpiarPng(byte[] d) {
        if (d.length < 8 + 12) {
            throw new ReglaNegocioException(ERROR);
        }
        for (int i = 0; i < PNG_FIRMA.length; i++) {
            if (d[i] != PNG_FIRMA[i]) {
                throw new ReglaNegocioException(ERROR);
            }
        }
        ByteArrayOutputStream salida = new ByteArrayOutputStream(d.length);
        salida.write(d, 0, 8);
        int pos = 8;
        boolean fin = false;
        while (pos + 12 <= d.length) {
            long longitud = entero(d, pos, 4, false);
            if (longitud > d.length - pos - 12) {
                throw new ReglaNegocioException(ERROR);
            }
            String tipo = new String(d, pos + 4, 4, StandardCharsets.ISO_8859_1);
            int total = (int) longitud + 12;
            if (!PNG_ELIMINAR.contains(tipo)) {
                salida.write(d, pos, total);
            }
            pos += total;
            if ("IEND".equals(tipo)) {
                fin = true;
                break;
            }
        }
        if (!fin) {
            throw new ReglaNegocioException(ERROR);
        }
        return salida.toByteArray();
    }

    // ------------------------------------------------------------------ WEBP

    private static byte[] limpiarWebp(byte[] d) {
        if (d.length < 12 || !"RIFF".equals(texto(d, 0)) || !"WEBP".equals(texto(d, 8))) {
            throw new ReglaNegocioException(ERROR);
        }
        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream(d.length);
        int pos = 12;
        while (pos + 8 <= d.length) {
            String tipo = texto(d, pos);
            long longitud = entero(d, pos + 4, 4, true);
            long relleno = longitud + (longitud & 1);
            if (relleno > d.length - pos - 8L) {
                throw new ReglaNegocioException(ERROR);
            }
            int total = 8 + (int) relleno;
            if (!WEBP_ELIMINAR.contains(tipo)) {
                byte[] trozo = new byte[total];
                System.arraycopy(d, pos, trozo, 0, total);
                if ("VP8X".equals(tipo) && longitud >= 1) {
                    trozo[8] &= ~(0x08 | 0x04);                 // bandera EXIF y XMP apagadas
                }
                cuerpo.writeBytes(trozo);
            }
            pos += total;
        }
        if (cuerpo.size() == 0) {
            throw new ReglaNegocioException(ERROR);
        }
        ByteArrayOutputStream salida = new ByteArrayOutputStream(cuerpo.size() + 12);
        salida.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
        long tamano = 4L + cuerpo.size();
        for (int i = 0; i < 4; i++) {
            salida.write((int) (tamano >> (8 * i)) & 0xFF);
        }
        salida.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        salida.writeBytes(cuerpo.toByteArray());
        return salida.toByteArray();
    }

    // ------------------------------------------------------------------ auxiliares

    private static int u8(byte[] d, int i) {
        return d[i] & 0xFF;
    }

    private static long entero(byte[] d, int pos, int bytes, boolean little) {
        long v = 0;
        for (int i = 0; i < bytes; i++) {
            int b = u8(d, little ? pos + bytes - 1 - i : pos + i);
            v = (v << 8) | b;
        }
        return v;
    }

    private static String texto(byte[] d, int pos) {
        return new String(d, pos, 4, StandardCharsets.ISO_8859_1);
    }
}
