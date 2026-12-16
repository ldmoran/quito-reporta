package ec.edu.espe.alertaquito.exception;

import org.springframework.security.authentication.DisabledException;

/** Las credenciales son correctas pero la persona todavía no confirmó su correo con el código de 6 dígitos. */
public class CuentaSinVerificarException extends DisabledException {

    public static final String CODIGO = "CUENTA_SIN_VERIFICAR";

    public CuentaSinVerificarException() {
        super("Falta verificar su correo. Ingrese el código de 6 dígitos que le enviamos.");
    }
}
