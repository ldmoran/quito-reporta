package ec.edu.espe.alertaquito;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Imágenes mínimas pero reales (el servicio las valida y les quita los metadatos), para las pruebas. */
public final class ImagenesDePrueba {

    private ImagenesDePrueba() {
    }

    public static byte[] jpeg() {
        return imagen("jpg");
    }

    public static byte[] png() {
        return imagen("png");
    }

    private static byte[] imagen(String formato) {
        try {
            BufferedImage im = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(im, formato, out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Un JPEG válido con un APP1 (EXIF con "GPS"), un APP13 (IPTC) y un comentario insertados tras el SOI. */
    public static byte[] jpegConMetadatos(int orientacion) {
        byte[] base = jpeg();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xD8);
        out.writeBytes(exif(orientacion, "GPSLatitude=-0.18;GPSLongitude=-78.46;Make=Pixel"));
        out.writeBytes(segmento(0xED, "Photoshop 3.0 IPTC datos sensibles".getBytes(StandardCharsets.US_ASCII)));
        out.writeBytes(segmento(0xFE, "comentario con direccion de casa".getBytes(StandardCharsets.US_ASCII)));
        out.write(base, 2, base.length - 2);
        return out.toByteArray();
    }

    /** APP1 con una etiqueta de orientación y, a continuación, texto que hace de datos sensibles. */
    private static byte[] exif(int orientacion, String sensible) {
        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream();
        cuerpo.writeBytes(new byte[]{'E', 'x', 'i', 'f', 0, 0});
        cuerpo.writeBytes(new byte[]{'M', 'M', 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08});
        cuerpo.writeBytes(new byte[]{0x00, 0x01, 0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, (byte) orientacion,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00});
        cuerpo.writeBytes(sensible.getBytes(StandardCharsets.US_ASCII));
        return segmento(0xE1, cuerpo.toByteArray());
    }

    private static byte[] segmento(int marcador, byte[] datos) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(marcador);
        int largo = datos.length + 2;
        out.write(largo >> 8);
        out.write(largo & 0xFF);
        out.writeBytes(datos);
        return out.toByteArray();
    }

    /** PNG válido con un chunk tEXt (ej.: ubicación) y un eXIf insertados antes de IEND. */
    public static byte[] pngConMetadatos() {
        byte[] base = png();
        int iend = base.length - 12;                   // IEND mide 12 bytes
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(base, 0, iend);
        out.writeBytes(chunkPng("tEXt", "Comment\0GPS -0.18 -78.46".getBytes(StandardCharsets.ISO_8859_1)));
        out.writeBytes(chunkPng("eXIf", new byte[]{'M', 'M', 0, 0x2A}));
        out.write(base, iend, 12);
        return out.toByteArray();
    }

    private static byte[] chunkPng(String tipo, byte[] datos) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(entero(datos.length, false));
        out.writeBytes(tipo.getBytes(StandardCharsets.ISO_8859_1));
        out.writeBytes(datos);
        out.writeBytes(new byte[]{0, 0, 0, 0});        // el CRC no se valida al limpiar
        return out.toByteArray();
    }

    /** WEBP mínimo: VP8X (con las banderas EXIF y XMP encendidas) + EXIF + XMP + un VP8 cualquiera. */
    public static byte[] webpConMetadatos() {
        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream();
        cuerpo.writeBytes(chunkWebp("VP8X", new byte[]{0x0C, 0, 0, 0, 0, 0, 0, 0, 0, 0}));
        cuerpo.writeBytes(chunkWebp("EXIF", "GPS -0.18 -78.46".getBytes(StandardCharsets.US_ASCII)));
        cuerpo.writeBytes(chunkWebp("XMP ", "<x:xmpmeta>casa</x:xmpmeta>".getBytes(StandardCharsets.US_ASCII)));
        cuerpo.writeBytes(chunkWebp("VP8 ", new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(entero(4 + cuerpo.size(), true));
        out.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(cuerpo.toByteArray());
        return out.toByteArray();
    }

    private static byte[] chunkWebp(String tipo, byte[] datos) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(tipo.getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(entero(datos.length, true));
        out.writeBytes(datos);
        if ((datos.length & 1) == 1) {
            out.write(0);
        }
        return out.toByteArray();
    }

    private static byte[] entero(int v, boolean little) {
        return little
                ? new byte[]{(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)}
                : new byte[]{(byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v};
    }
}
