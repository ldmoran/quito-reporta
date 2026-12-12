package ec.edu.espe.alertaquito.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record ReenviarCodigoRequest(@NotBlank String usuario) {
}
