package ec.edu.espe.alertaquito.dto;

/** Datos de una cuenta del servicio de identidad que otros servicios pueden ver (nunca la clave). */
public record CuentaDTO(Integer id, String usuario, String nombreCompleto, String correo, String cedula) {
}
