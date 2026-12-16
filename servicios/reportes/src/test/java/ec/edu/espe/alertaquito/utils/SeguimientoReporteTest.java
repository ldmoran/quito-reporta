package ec.edu.espe.alertaquito.utils;

import ec.edu.espe.alertaquito.entity.negocio.EstadoReporte;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class SeguimientoReporteTest {

    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 12, 11, 12, 0);

    @Test
    void una_emergencia_sin_tomar_pasa_a_sin_respuesta_a_los_30_minutos() {
        assertFalse(SeguimientoReporte.sinRespuesta(EstadoReporte.REGISTRADO, true, AHORA.minusMinutes(29), AHORA));
        assertTrue(SeguimientoReporte.sinRespuesta(EstadoReporte.REGISTRADO, true, AHORA.minusMinutes(30), AHORA));
    }

    @Test
    void un_reporte_normal_espera_48_horas() {
        assertFalse(SeguimientoReporte.sinRespuesta(EstadoReporte.REGISTRADO, false, AHORA.minusHours(47), AHORA));
        assertTrue(SeguimientoReporte.sinRespuesta(EstadoReporte.REGISTRADO, false, AHORA.minusHours(48), AHORA));
    }

    @Test
    void solo_los_registrados_pueden_estar_sin_respuesta() {
        for (EstadoReporte e : EstadoReporte.values()) {
            if (e != EstadoReporte.REGISTRADO) {
                assertFalse(SeguimientoReporte.sinRespuesta(e, true, AHORA.minusDays(5), AHORA), e.name());
                assertEquals(0, SeguimientoReporte.horasEspera(e, AHORA.minusDays(5), AHORA), e.name());
            }
        }
    }

    @Test
    void cuenta_las_horas_de_espera() {
        assertEquals(5, SeguimientoReporte.horasEspera(EstadoReporte.REGISTRADO, AHORA.minusHours(5).minusMinutes(30), AHORA));
        assertEquals(0, SeguimientoReporte.horasEspera(EstadoReporte.REGISTRADO, AHORA.plusHours(1), AHORA));
    }
}
