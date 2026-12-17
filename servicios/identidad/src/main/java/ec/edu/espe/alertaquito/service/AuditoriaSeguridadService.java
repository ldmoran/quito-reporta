package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.dto.AuditoriaDTO;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Solo lectura de la tabla AUDITORIA de la base de SEGURIDAD (la alimentan los triggers). El servicio de reportes
 * junta esta parte con la de la base de negocio para mostrar al administrador una sola pantalla.
 */
@Service
public class AuditoriaSeguridadService {

    /** Tabla auditada -> [tabla de historial, columna con el id]. Lista blanca: nada del usuario va al SQL. */
    private static final Map<String, String[]> HISTORIALES = Map.of(
            "USUARIO", new String[]{"usuario_hist", "id_usuario"},
            "PERFIL", new String[]{"perfil_hist", "id_perfil"});

    private static final String SELECT = """
            SELECT id_auditoria, nombre_tabla, CAST(id_registro AS VARCHAR) AS id_registro, accion,
                   usuario_accion, fecha_accion, descripcion
              FROM auditoria
             WHERE (CAST(:tabla AS VARCHAR) IS NULL OR nombre_tabla = CAST(:tabla AS VARCHAR))
               AND (CAST(:accion AS VARCHAR) IS NULL OR accion = CAST(:accion AS VARCHAR))
               AND (CAST(:usuario AS VARCHAR) IS NULL OR LOWER(usuario_accion) LIKE LOWER(CAST(:usuario AS VARCHAR)))
             ORDER BY fecha_accion DESC, id_auditoria DESC
             LIMIT :limite
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public AuditoriaSeguridadService(@Qualifier("seguridadDataSource") DataSource seguridad) {
        this.jdbc = new NamedParameterJdbcTemplate(seguridad);
    }

    /** @param usuario ya viene con los comodines (%texto%) o null. */
    public List<AuditoriaDTO> buscar(String tabla, String accion, String usuario, int limite) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("tabla", tabla).addValue("accion", accion).addValue("usuario", usuario)
                .addValue("limite", Math.max(1, Math.min(limite, 500)));
        return jdbc.query(SELECT, p, (rs, n) -> new AuditoriaDTO("SEGURIDAD", rs.getLong("id_auditoria"),
                rs.getString("nombre_tabla"), rs.getString("id_registro"), rs.getString("accion"),
                rs.getString("usuario_accion"), rs.getTimestamp("fecha_accion").toLocalDateTime(),
                rs.getString("descripcion")));
    }

    public List<String> tablas() {
        return jdbc.getJdbcTemplate().queryForList("SELECT DISTINCT nombre_tabla FROM auditoria", String.class);
    }

    /** Las copias sucesivas de un registro (antes/despues de cada cambio). */
    public List<Map<String, Object>> historial(String tabla, String idRegistro) {
        String[] destino = HISTORIALES.get(tabla == null ? "" : tabla.toUpperCase());
        if (destino == null) {
            throw new ReglaNegocioException("Esa tabla no tiene historial de cambios.");
        }
        int id;
        try {
            id = Integer.parseInt(idRegistro);
        } catch (NumberFormatException e) {
            throw new ReglaNegocioException("Identificador de registro invalido.");
        }
        // destino[0] y destino[1] salen de la lista blanca de arriba, nunca del usuario.
        List<Map<String, Object>> filas = jdbc.queryForList(
                "SELECT * FROM " + destino[0] + " WHERE " + destino[1] + " = :id ORDER BY id_hist", // NOSONAR: tabla y columna salen de una lista blanca fija
                new MapSqlParameterSource("id", id));
        List<Map<String, Object>> resultado = new ArrayList<>();
        for (Map<String, Object> fila : filas) {
            resultado.add(new LinkedHashMap<>(fila));
        }
        return resultado;
    }
}
