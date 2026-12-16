package ec.edu.espe.alertaquito.dto;

import ec.edu.espe.alertaquito.entity.negocio.Reporte;
import ec.edu.espe.alertaquito.utils.SeguimientoReporte;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * @param sinRespuesta true si el reporte sigue REGISTRADO pasado el plazo (1 h en emergencias, 24 h en el resto).
 *                     Es una alerta de seguimiento, no una promesa de atención.
 * @param horasEspera  horas desde que se creó, mientras siga REGISTRADO (0 en los demás estados)
 * @param esEmergencia el tipo de incidente se trata como emergencia
 */
public record ReporteResumenDTO(Long id, String codigo, String tipoIncidente, String entidad, Short prioridad,
                                String estado, String descripcion, BigDecimal latitud, BigDecimal longitud,
                                String direccion, LocalDateTime fechaCreacion, LocalDateTime fechaActualizacion,
                                boolean sinRespuesta, long horasEspera, boolean esEmergencia) {

    public static ReporteResumenDTO desde(Reporte r) {
        return desde(r, LocalDateTime.now());
    }

    public static ReporteResumenDTO desde(Reporte r, LocalDateTime ahora) {
        boolean emergencia = Boolean.TRUE.equals(r.getTipoIncidente().getEsEmergencia());
        return new ReporteResumenDTO(r.getIdReporte(), r.getCodigo(), r.getTipoIncidente().getNombre(),
                r.getTipoIncidente().getEntidad().getCodigo(), r.getPrioridad(), r.getEstado().name(),
                r.getDescripcion(), r.getUbicacion().getLatitud(), r.getUbicacion().getLongitud(),
                r.getUbicacion().getDireccion(), r.getFechaCreacion(), r.getFechaActualizacion(),
                SeguimientoReporte.sinRespuesta(r.getEstado(), emergencia, r.getFechaCreacion(), ahora),
                SeguimientoReporte.horasEspera(r.getEstado(), r.getFechaCreacion(), ahora), emergencia);
    }
}
