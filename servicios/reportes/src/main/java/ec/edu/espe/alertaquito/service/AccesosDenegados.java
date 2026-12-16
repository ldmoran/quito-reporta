package ec.edu.espe.alertaquito.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;

/**
 * RNF-08: deja en la tabla AUDITORIA cada intento de acceso no autorizado a un reporte. Se escribe con una conexion
 * propia (y autocommit) a proposito: la solicitud termina con una excepcion 403 y su transaccion se deshace, y el
 * registro del intento no debe deshacerse con ella.
 */
@Component
public class AccesosDenegados {

    private static final Logger log = LoggerFactory.getLogger(AccesosDenegados.class);
    private static final String SQL = "insert into auditoria (nombre_tabla, id_registro, accion, usuario_accion, descripcion) "
            + "values ('REPORTE', ?, 'ACCESO_DENEGADO', ?, ?)";

    private final DataSource negocio;

    public AccesosDenegados(@Qualifier("negocioDataSource") DataSource negocio) {
        this.negocio = negocio;
    }

    public void registrar(Long idReporte, String usuario, String detalle) {
        try (Connection c = negocio.getConnection(); PreparedStatement st = c.prepareStatement(SQL)) {
            st.setLong(1, idReporte);
            st.setString(2, usuario);
            st.setString(3, detalle);
            st.executeUpdate();
        } catch (Exception e) {
            // Que el registro falle no debe convertir un 403 en un 500: se avisa en el log y se sigue.
            log.error("No se pudo registrar el acceso denegado al reporte {} de {}", idReporte, usuario, e);
        }
    }
}
