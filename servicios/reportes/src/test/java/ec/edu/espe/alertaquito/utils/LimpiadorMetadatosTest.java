package ec.edu.espe.alertaquito.utils;

import ec.edu.espe.alertaquito.ImagenesDePrueba;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class LimpiadorMetadatosTest {

    private static boolean contiene(byte[] datos, String texto) {
        return new String(datos, StandardCharsets.ISO_8859_1).contains(texto);
    }

    @Test
    void jpeg_pierde_el_exif_el_iptc_y_los_comentarios_pero_sigue_siendo_una_imagen() throws Exception {
        byte[] sucio = ImagenesDePrueba.jpegConMetadatos(1);
        assertTrue(contiene(sucio, "GPSLatitude"), "la fixture debe traer datos sensibles");

        byte[] limpio = LimpiadorMetadatos.limpiar(sucio, "image/jpeg");

        assertFalse(contiene(limpio, "GPSLatitude"));
        assertFalse(contiene(limpio, "Pixel"));
        assertFalse(contiene(limpio, "IPTC"));
        assertFalse(contiene(limpio, "casa"));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(limpio)), "debe seguir siendo un JPEG que se puede abrir");
    }

    @Test
    void jpeg_conserva_solo_la_orientacion_para_que_la_foto_no_salga_girada() {
        byte[] limpio = LimpiadorMetadatos.limpiar(ImagenesDePrueba.jpegConMetadatos(6), "image/jpeg");

        // APP1 mínimo: FF E1 00 22 "Exif\0\0" "MM" ... etiqueta 0x0112 con valor 6
        assertEquals((byte) 0xFF, limpio[2]);
        assertEquals((byte) 0xE1, limpio[3]);
        assertEquals(0x22, limpio[5]);
        assertEquals(6, limpio[2 + 2 + 2 + 6 + 8 + 2 + 8 + 1]);
        assertFalse(contiene(limpio, "GPSLatitude"));
    }

    @Test
    void jpeg_con_orientacion_normal_no_deja_ningun_exif() {
        byte[] limpio = LimpiadorMetadatos.limpiar(ImagenesDePrueba.jpegConMetadatos(1), "image/jpeg");

        assertFalse(contiene(limpio, "Exif"));
    }

    @Test
    void png_pierde_los_chunks_de_texto_y_exif() throws Exception {
        byte[] sucio = ImagenesDePrueba.pngConMetadatos();
        assertTrue(contiene(sucio, "tEXt"));

        byte[] limpio = LimpiadorMetadatos.limpiar(sucio, "image/png");

        assertFalse(contiene(limpio, "tEXt"));
        assertFalse(contiene(limpio, "eXIf"));
        assertFalse(contiene(limpio, "GPS"));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(limpio)));
    }

    @Test
    void webp_pierde_exif_y_xmp_y_apaga_las_banderas() {
        byte[] limpio = LimpiadorMetadatos.limpiar(ImagenesDePrueba.webpConMetadatos(), "image/webp");

        assertFalse(contiene(limpio, "EXIF"));
        assertFalse(contiene(limpio, "XMP"));
        assertFalse(contiene(limpio, "GPS"));
        assertTrue(contiene(limpio, "VP8X"));
        assertEquals(0, limpio[20] & (0x08 | 0x04), "las banderas EXIF/XMP del VP8X deben quedar apagadas");
        long declarado = (limpio[4] & 0xFFL) | ((limpio[5] & 0xFFL) << 8) | ((limpio[6] & 0xFFL) << 16)
                | ((limpio[7] & 0xFFL) << 24);
        assertEquals(limpio.length - 8, declarado, "el tamano del RIFF debe coincidir con el archivo");
    }

    @Test
    void un_archivo_que_no_es_la_imagen_declarada_se_rechaza() {
        assertThrows(ReglaNegocioException.class, () -> LimpiadorMetadatos.limpiar(new byte[]{1, 2, 3}, "image/jpeg"));
        assertThrows(ReglaNegocioException.class,
                () -> LimpiadorMetadatos.limpiar("hola mundo".getBytes(StandardCharsets.UTF_8), "image/png"));
        assertThrows(ReglaNegocioException.class,
                () -> LimpiadorMetadatos.limpiar(ImagenesDePrueba.png(), "image/jpeg"));
        assertThrows(ReglaNegocioException.class, () -> LimpiadorMetadatos.limpiar(ImagenesDePrueba.jpeg(), "text/plain"));
    }

    @Test
    void un_jpeg_cortado_se_rechaza_en_vez_de_guardarse_a_medias() {
        byte[] jpeg = ImagenesDePrueba.jpeg();
        byte[] cortado = java.util.Arrays.copyOf(jpeg, 20);

        assertThrows(ReglaNegocioException.class, () -> LimpiadorMetadatos.limpiar(cortado, "image/jpeg"));
    }
}
