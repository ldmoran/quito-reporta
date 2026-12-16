package ec.edu.espe.alertaquito.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ActualizarCuentaRequest(
        @NotBlank @Size(max = 150) String nombreCompleto,
        @Pattern(regexp = "\\d{10,13}", message = "La cedula debe tener entre 10 y 13 digitos") String cedula,
        @NotBlank @Email @Size(max = 150) String correo) {
}
