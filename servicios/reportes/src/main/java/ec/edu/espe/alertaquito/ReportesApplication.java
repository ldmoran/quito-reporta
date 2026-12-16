package ec.edu.espe.alertaquito;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Microservicio de REPORTES: el ciclo de vida de un reporte (crear, derivar, atender, cerrar), la bandeja, las fotos,
 * los funcionarios designados a cada entidad, las estadisticas y la auditoria. Usa la base de negocio. Para las
 * cuentas de los funcionarios habla con el servicio de identidad por HTTP.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ReportesApplication {
    public static void main(String[] args) {
        SpringApplication.run(ReportesApplication.class, args);
    }
}
