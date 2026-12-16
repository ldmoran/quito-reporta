package ec.edu.espe.alertaquito.dto;

/**
 * Respuesta de crear una cuenta. La clave temporal viaja UNA sola vez, hacia el administrador; el servicio de
 * identidad no la guarda en claro.
 */
public record CuentaCreadaDTO(CuentaDTO cuenta, String clave, boolean correoEnviado) {
}
