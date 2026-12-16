package ec.edu.espe.alertaquito.dto;

import ec.edu.espe.alertaquito.utils.ClaveSegura;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Lo que el servicio de reportes le pide a identidad cuando el administrador crea un funcionario. */
public record CrearCuentaRequest(
        @NotBlank @Size(max = 150) String nombreCompleto,
        @Pattern(regexp = "\\d{10,13}", message = "La cedula debe tener entre 10 y 13 digitos") String cedula,
        @NotBlank @Email @Size(max = 150) String correo,
        @NotBlank @Size(min = 4, max = 50)
        @Pattern(regexp = "[A-Za-z0-9._-]+", message = "Solo letras, numeros, punto, guion y guion bajo") String usuario,
        /** Opcional: si no se envia, identidad genera una clave temporal. */
        @ClaveSegura String password,
        @NotBlank String perfil) {
}
