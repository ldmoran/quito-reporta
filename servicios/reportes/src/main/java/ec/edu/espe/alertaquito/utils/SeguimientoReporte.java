package ec.edu.espe.alertaquito.utils;

import ec.edu.espe.alertaquito.entity.negocio.EstadoReporte;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Seguimiento de los reportes que siguen sin respuesta.
 *
 * <p>La atención de las entidades es simulada y NO está garantizada: un reporte REGISTRADO que supera el plazo
 * se marca como "sin respuesta". Eso sirve para tres cosas: el funcionario lo ve primero, el administrador lo
 * cuenta en las estadísticas y al ciudadano se le explica que puede llamar al 911 si es urgente.
 * Plazo corto para emergencias, más largo para el resto.</p>
 */
public final class SeguimientoReporte {

    public static final Duration PLAZO_EMERGENCIA = Duration.ofMinutes(30);
    public static final Duration PLAZO_NORMAL = Duration.ofHours(48);

    /** Zona con la que se interpretan las fechas guardadas (las mismas que genera LocalDateTime.now()). */
    private static final ZoneId ZONA = ZoneId.systemDefault();

    private SeguimientoReporte() {
    }

    public static Duration plazo(boolean emergencia) {
        return emergencia ? PLAZO_EMERGENCIA : PLAZO_NORMAL;
    }

    /** Solo un reporte REGISTRADO (nadie lo ha tomado todavía) puede estar "sin respuesta". */
    public static boolean sinRespuesta(EstadoReporte estado, boolean emergencia, LocalDateTime creado,
                                       LocalDateTime ahora) {
        if (estado != EstadoReporte.REGISTRADO || creado == null) {
            return false;
        }
        return Duration.between(creado.atZone(ZONA), ahora.atZone(ZONA)).compareTo(plazo(emergencia)) >= 0;
    }

    /** Horas completas desde la creación; 0 si no aplica. */
    public static long horasEspera(EstadoReporte estado, LocalDateTime creado, LocalDateTime ahora) {
        if (estado != EstadoReporte.REGISTRADO || creado == null) {
            return 0;
        }
        return Math.max(0, Duration.between(creado.atZone(ZONA), ahora.atZone(ZONA)).toHours());
    }
}
