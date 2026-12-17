package ec.edu.espe.alertaquito.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlantillaCorreoTest {

    @Test
    void restablecimientoTraBotonEnlaceYVigencia() {
        String html = PlantillaCorreo.restablecimiento("Ana Perez", "ana", "http://localhost:4200/restablecer?token=abc", 30);

        assertTrue(html.contains("Restablecer contraseña"));
        assertTrue(html.contains("href=\"http://localhost:4200/restablecer?token=abc\""));
        assertTrue(html.contains("30 minutos"));
        assertTrue(html.contains("ALERTA QUITO"));
    }

    @Test
    void credencialesMuestraUsuarioYClaveTemporal() {
        String html = PlantillaCorreo.credenciales("Ana", "http://localhost:4200", "ana.perez", "Temp1234*");

        assertTrue(html.contains("ana.perez"));
        assertTrue(html.contains("Temp1234*"));
        assertTrue(html.contains("Ingresar al sistema"));
    }

    @Test
    void verificacionMuestraElCodigoYSuVigencia() {
        String html = PlantillaCorreo.verificacion("Ana Perez", "482915", 10);

        assertTrue(html.contains("482915"));
        assertTrue(html.contains("10 minutos"));
        assertTrue(html.contains("ALERTA QUITO"));
    }

    @Test
    void suspensionIndicaLaCuentaYCuantosReportesFalsosTiene() {
        String html = PlantillaCorreo.suspension("Admin", "http://localhost:4200", "ana.perez", "Ana <Perez>", 3);

        assertTrue(html.contains("ana.perez"));
        assertTrue(html.contains("3"));
        assertTrue(html.contains("Ana &lt;Perez&gt;"), "el nombre se escapa");
        assertFalse(html.contains("Ana <Perez>"));
    }

    @Test
    void escapaElTextoVariableParaEvitarInyeccionDeHtml() {
        String html = PlantillaCorreo.credenciales("<script>alert(1)</script>", "http://x", "u\"><b>", "c&d");

        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("u\"><b>"));
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("c&amp;d"));
    }
}
