package ec.edu.espe.alertaquito;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Microservicio de CATALOGO: los tipos de incidente y las entidades que atienden, y su mantenimiento por el
 * administrador. Usa la base de negocio (alerta_quito), donde los triggers derivan cada reporte segun este catalogo.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CatalogoApplication {
    public static void main(String[] args) {
        SpringApplication.run(CatalogoApplication.class, args);
    }
}
