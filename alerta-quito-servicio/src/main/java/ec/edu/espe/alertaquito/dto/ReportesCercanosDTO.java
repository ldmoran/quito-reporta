package ec.edu.espe.alertaquito.dto;

import java.time.LocalDateTime;

/**
 * Aviso de posible duplicado: cuántos reportes abiertos del mismo tipo hay a pocos metros. A propósito solo da la
 * cantidad y la fecha del más reciente (nada de códigos, autores ni descripciones de otras personas).
 */
public record ReportesCercanosDTO(long cantidad, LocalDateTime masReciente, int metros) {
}
