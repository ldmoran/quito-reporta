package ec.edu.espe.alertaquito.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerificarCorreoRequest(
        @NotBlank String usuario,
        @NotBlank @Pattern(regexp = "\\d{6}", message = "El código tiene 6 dígitos") String codigo) {
}
