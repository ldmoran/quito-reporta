package ec.edu.espe.alertaquito.dto;

import java.util.Map;

/** @param sinRespuesta reportes REGISTRADOS que superaron el plazo de seguimiento (ver SeguimientoReporte). */
public record EstadisticasDTO(long total, Map<String, Long> porEstado, Map<String, Long> porTipo, long sinRespuesta) {
}
