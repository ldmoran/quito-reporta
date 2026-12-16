package ec.edu.espe.alertaquito.exception;

/** Otro microservicio (por ejemplo identidad) no respondio. Se contesta 503 con un mensaje claro. */
public class ServicioNoDisponibleException extends RuntimeException {
    public ServicioNoDisponibleException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
