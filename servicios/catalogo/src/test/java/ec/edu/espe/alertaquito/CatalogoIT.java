package ec.edu.espe.alertaquito;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

import ec.edu.espe.alertaquito.auth.security.JwtService;
import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.config.AppProperties;
import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integracion del servicio de CATALOGO: un Postgres real con reset_bd.sql (sus triggers incluidos) y HTTP real contra
 * los controladores. Los tokens se firman aqui con el mismo secreto que usa identidad. Necesita Docker.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class CatalogoIT {

    static final PostgreSQLContainer<?> NEGOCIO = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("neg");

    static {
        NEGOCIO.start();
        try {
            String sql = new String(CatalogoIT.class.getResourceAsStream("/reset_bd.sql").readAllBytes(), StandardCharsets.UTF_8);
            try (Connection c = DriverManager.getConnection(NEGOCIO.getJdbcUrl(), NEGOCIO.getUsername(), NEGOCIO.getPassword())) {
                c.createStatement().execute(sql);
            }
        } catch (IOException | SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", NEGOCIO::getJdbcUrl);
        r.add("spring.datasource.username", NEGOCIO::getUsername);
        r.add("spring.datasource.password", NEGOCIO::getPassword);
        // Estas pruebas hacen decenas de solicitudes seguidas desde la misma IP: el limite se sube a un valor
        // inalcanzable. El limite en si se prueba aparte (LimiteSolicitudesFilterTest).
        r.add("app.limites.general-por-minuto", () -> "1000000");
        r.add("app.limites.cuentas-por-minuto", () -> "1000000");
        r.add("app.limites.reportes-por-hora", () -> "1000000");
        r.add("app.limites.login-por-minuto", () -> "1000000");
    }

    @Autowired MockMvc mvc;
    @Autowired @Qualifier("negocioDataSource") DataSource negocio;

    // ------------------------------------------------------------ tokens
    // Identidad firma el JWT y los demas servicios solo lo verifican con el mismo secreto: aqui se firma uno igual
    // para las cuatro personas de los datos iniciales (ids de seguridad 1..4, igual que reset_seguridad.sql).

    @Autowired JwtService jwt;

    String token(String usuario, String clave) {
        return switch (usuario) {
            case "admin" -> tokenDe(1, "admin", "Administrador del Sistema", "admin@alertaquito.ec", "ADMINI");
            case "func.epmmop" -> tokenDe(2, "func.epmmop", "Funcionario EPMMOP", "funcionario.epmmop@quito.ec", "FUNCIO");
            case "func.policia" -> tokenDe(3, "func.policia", "Funcionario Policía", "funcionario.policia@quito.ec", "FUNCIO");
            case "ciudadano.demo" -> tokenDe(4, "ciudadano.demo", "Ciudadano de Prueba", "ciudadano@alertaquito.ec", "CIUDAD");
            default -> throw new IllegalArgumentException(usuario);
        };
    }

    String tokenDe(int idSeguridad, String usuario, String nombre, String correo, String perfil) {
        return jwt.generar(new UsuarioAutenticado(null, idSeguridad, usuario, nombre, correo, java.util.Set.of(perfil), false));
    }

    String ciudadano() {
        return token("ciudadano.demo", "Ciud123*");
    }

    String admin() {
        return token("admin", "Admin123*");
    }

    int idTipo(String token, String nombre) throws Exception {
        String cuerpo = mvc.perform(get("/api/tipos-incidente").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        java.util.List<Integer> ids = JsonPath.read(cuerpo, "$[?(@.nombre=='" + nombre + "')].id");
        return ids.get(0);
    }

    ResultActions json(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String token, String cuerpo) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo == null ? "" : cuerpo));
    }

    int idDe(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id");
    }

    @Test
    void elAdministradorAgregaUnaEntidadYUnTipoDeIncidenteYApareceEnElFormulario() throws Exception {
        String admin = admin();
        String sufijo = UUID.randomUUID().toString().substring(0, 4).toUpperCase();

        int idEntidad = idDe(json(post("/api/admin/mantenimiento/entidades"), admin,
                "{\"codigo\":\"t" + sufijo.toLowerCase() + "\",\"nombre\":\"Entidad de prueba " + sufijo + "\",\"descripcion\":\"Creada en una prueba\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("T" + sufijo))   // se guarda en mayusculas
                .andExpect(jsonPath("$.estado").value("A")));
        int idTipo = idDe(json(post("/api/admin/mantenimiento/tipos-incidente"), admin,
                "{\"nombre\":\"Fuga de gas " + sufijo + "\",\"idEntidad\":" + idEntidad + ",\"prioridadBase\":1,\"esEmergencia\":true}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.entidadCodigo").value("T" + sufijo)));

        // Aparece en el formulario del ciudadano.
        String ciud = ciudadano();
        mvc.perform(get("/api/tipos-incidente").header("Authorization", "Bearer " + ciud))
                .andExpect(jsonPath("$[?(@.id==" + idTipo + ")].entidadCodigo").value("T" + sufijo));
        // (que el reporte llegue a la entidad nueva lo prueban ReportesIT y la prueba de humo, que usan reportes)
    }

    @Test
    void elMantenimientoValidaDuplicadosYReglasDeNegocio() throws Exception {
        String admin = admin();
        // codigo repetido (EPMMOP viene en los datos iniciales), sin importar mayusculas
        json(post("/api/admin/mantenimiento/entidades"), admin, "{\"codigo\":\"epmmop\",\"nombre\":\"Otra\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("EPMMOP")));
        json(post("/api/admin/mantenimiento/entidades"), admin, "{\"codigo\":\"mal codigo!\",\"nombre\":\"X\"}")
                .andExpect(status().isBadRequest());
        // nombre de tipo repetido
        json(post("/api/admin/mantenimiento/tipos-incidente"), admin,
                "{\"nombre\":\"bache\",\"idEntidad\":1,\"prioridadBase\":3,\"esEmergencia\":false}")
                .andExpect(status().isBadRequest());
        // una emergencia debe ser prioridad 1
        json(post("/api/admin/mantenimiento/tipos-incidente"), admin,
                "{\"nombre\":\"Emergencia floja\",\"idEntidad\":1,\"prioridadBase\":3,\"esEmergencia\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("prioridad 1")));
        // prioridad fuera de rango
        json(post("/api/admin/mantenimiento/tipos-incidente"), admin,
                "{\"nombre\":\"Fuera de rango\",\"idEntidad\":1,\"prioridadBase\":9,\"esEmergencia\":false}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void unTipoDesactivadoDejaDeOfrecerseYNoSeCambiaLaEntidadSiYaTieneReportes() throws Exception {
        String admin = admin();
        String ciud = ciudadano();
        String sufijo = UUID.randomUUID().toString().substring(0, 6);
        int idTipo = idDe(json(post("/api/admin/mantenimiento/tipos-incidente"), admin,
                "{\"nombre\":\"Tipo temporal " + sufijo + "\",\"idEntidad\":1,\"prioridadBase\":4,\"esEmergencia\":false}")
                .andExpect(status().isCreated()));
        reporteDirecto(idTipo);

        // ya tiene un reporte: no se puede pasar a otra entidad
        json(put("/api/admin/mantenimiento/tipos-incidente/" + idTipo), admin,
                "{\"nombre\":\"Tipo temporal " + sufijo + "\",\"idEntidad\":2,\"prioridadBase\":4,\"esEmergencia\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("reporte(s)")));
        // pero si se puede renombrar y cambiar la prioridad
        json(put("/api/admin/mantenimiento/tipos-incidente/" + idTipo), admin,
                "{\"nombre\":\"Tipo renombrado " + sufijo + "\",\"idEntidad\":1,\"prioridadBase\":2,\"esEmergencia\":false}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.prioridadBase").value(2)).andExpect(jsonPath("$.reportes").value(1));

        // desactivar: desaparece del formulario y ya no se puede reportar con el
        json(patch("/api/admin/mantenimiento/tipos-incidente/" + idTipo + "/estado"), admin, "{\"activo\":false}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("I"));
        mvc.perform(get("/api/tipos-incidente").header("Authorization", "Bearer " + ciud))
                .andExpect(jsonPath("$[?(@.id==" + idTipo + ")]").isEmpty());
        // el administrador lo sigue viendo y puede reactivarlo
        mvc.perform(get("/api/admin/mantenimiento/tipos-incidente").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.id==" + idTipo + ")].estado").value("I"));
        json(patch("/api/admin/mantenimiento/tipos-incidente/" + idTipo + "/estado"), admin, "{\"activo\":true}")
                .andExpect(jsonPath("$.estado").value("A"));
    }

    @Test
    void noSeDesactivaUnaEntidadConTiposActivosYSiCuandoYaNoTieneNada() throws Exception {
        String admin = admin();
        String sufijo = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        int idEntidad = idDe(json(post("/api/admin/mantenimiento/entidades"), admin,
                "{\"codigo\":\"d" + sufijo + "\",\"nombre\":\"Temporal " + sufijo + "\"}").andExpect(status().isCreated()));
        int idTipo = idDe(json(post("/api/admin/mantenimiento/tipos-incidente"), admin,
                "{\"nombre\":\"Tipo de la temporal " + sufijo + "\",\"idEntidad\":" + idEntidad + ",\"prioridadBase\":3,\"esEmergencia\":false}")
                .andExpect(status().isCreated()));

        json(patch("/api/admin/mantenimiento/entidades/" + idEntidad + "/estado"), admin, "{\"activo\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("tipo(s) de incidente activo(s)")));

        json(patch("/api/admin/mantenimiento/tipos-incidente/" + idTipo + "/estado"), admin, "{\"activo\":false}").andExpect(status().isOk());
        json(patch("/api/admin/mantenimiento/entidades/" + idEntidad + "/estado"), admin, "{\"activo\":false}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("I"));
        // con la entidad inactiva ya no se puede reactivar el tipo
        json(patch("/api/admin/mantenimiento/tipos-incidente/" + idTipo + "/estado"), admin, "{\"activo\":true}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void elMantenimientoEsSoloParaElAdministrador() throws Exception {
        for (String tk : new String[]{ciudadano(), token("func.epmmop", "Func123*")}) {
            mvc.perform(get("/api/admin/mantenimiento/entidades").header("Authorization", "Bearer " + tk)).andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/mantenimiento/tipos-incidente").header("Authorization", "Bearer " + tk)).andExpect(status().isForbidden());
            json(post("/api/admin/mantenimiento/entidades"), tk, "{\"codigo\":\"HACK\",\"nombre\":\"x\"}").andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/admin/mantenimiento/entidades")).andExpect(status().isUnauthorized());
    }

    /** Un reporte ya existente de ese tipo (se inserta directo: aqui no hay servicio de reportes). */
    void reporteDirecto(int idTipo) throws SQLException {
        // La base exige la foto de evidencia al terminar la transaccion: reporte y evidencia van juntos.
        try (Connection c = negocio.getConnection()) {
            c.setAutoCommit(false);
            try (var st = c.createStatement()) {
                var rs = st.executeQuery("insert into reporte (id_ciudadano, id_tipo_incidente, descripcion) "
                        + "values (4, " + idTipo + ", 'prueba') returning id_reporte");
                rs.next();
                long id = rs.getLong(1);
                st.executeUpdate("insert into evidencia (id_reporte, tipo, nombre_archivo, ruta_archivo, content_type, subido_por) "
                        + "values (" + id + ", 'CREACION', 'f.jpg', 'f.jpg', 'image/jpeg', 'ciudadano.demo')");
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    @Test
    void elCatalogoLoVeCualquierPersonaConSesionYNadieSinSesion() throws Exception {
        mvc.perform(get("/api/tipos-incidente").header("Authorization", "Bearer " + ciudadano()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.nombre=='Bache')]").isNotEmpty());
        mvc.perform(get("/api/entidades").header("Authorization", "Bearer " + ciudadano()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.codigo=='EPMMOP')]").isNotEmpty());
        mvc.perform(get("/api/tipos-incidente")).andExpect(status().isUnauthorized());
    }

    @Test
    void unTokenFirmadoConOtroSecretoSeRechaza() throws Exception {
        String ajeno = new JwtService(new AppProperties(new AppProperties.Jwt("otro-secreto-que-nadie-conoce-0123456789", 60), null, null, null))
                .generar(new UsuarioAutenticado(null, 1, "admin", "Admin", "a@x.ec", java.util.Set.of("ADMINI"), false));
        mvc.perform(get("/api/admin/mantenimiento/entidades").header("Authorization", "Bearer " + ajeno))
                .andExpect(status().isUnauthorized());
    }
}
