package ec.edu.espe.alertaquito;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Microservicio de IDENTIDAD: quien es cada persona. Cuentas, login (emite el JWT), registro con codigo por correo,
 * recuperacion de clave, bloqueo por intentos. Es el unico que toca la base de seguridad (alerta_quito_seguridad).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class IdentidadApplication {
    public static void main(String[] args) {
        SpringApplication.run(IdentidadApplication.class, args);
    }
}
