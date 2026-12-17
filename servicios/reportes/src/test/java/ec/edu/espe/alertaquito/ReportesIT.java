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
import com.sun.net.httpserver.HttpServer;
import javax.sql.DataSource;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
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
 * Integracion del servicio de REPORTES: un Postgres real con reset_bd.sql (sus triggers incluidos) y HTTP real contra
 * los controladores. Identidad es otro servicio: aqui se simula con un servidor HTTP minimo (IdentidadFalsa) que
 * contesta lo que contestaria el real, y los tokens se firman con el mismo secreto. Lo que cruza servicios de verdad
 * (crear un funcionario, la auditoria de las dos bases) lo cubre ademas scripts/prueba_humo.py. Necesita Docker.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class ReportesIT {

    static final PostgreSQLContainer<?> NEGOCIO = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("neg");
    static final Path EVIDENCIAS;
    static final HttpServer IDENTIDAD;
    /** Lo ultimo que identidad recibio: metodo, ruta y cabecera Authorization. */
    static final AtomicReference<String> ULTIMA = new AtomicReference<>();
    /** La ultima consulta de auditoria que identidad recibio, tal como llego por la red (ya codificada). */
    static final AtomicReference<String> ULTIMA_AUDITORIA = new AtomicReference<>();
    /** Ultima peticion de suspension que identidad recibio (RF-26), con la cabecera del secreto entre servicios. */
    static final java.util.List<String> SUSPENSIONES = new java.util.concurrent.CopyOnWriteArrayList<>();
    static final AtomicBoolean IDENTIDAD_CAIDA = new AtomicBoolean(false);

    static {
        NEGOCIO.start();
        try {
            String sql = new String(ReportesIT.class.getResourceAsStream("/reset_bd.sql").readAllBytes(), StandardCharsets.UTF_8);
            try (Connection c = DriverManager.getConnection(NEGOCIO.getJdbcUrl(), NEGOCIO.getUsername(), NEGOCIO.getPassword())) {
                c.createStatement().execute(sql);
            }
            EVIDENCIAS = Files.createTempDirectory("evidencias-it");
            IDENTIDAD = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException | SQLException e) {
            throw new IllegalStateException(e);
        }
        IDENTIDAD.createContext("/", ex -> {
            ULTIMA.set(ex.getRequestMethod() + " " + ex.getRequestURI() + " | " + ex.getRequestHeaders().getFirst("Authorization"));
            String ruta = ex.getRequestURI().getPath();
            int codigo = 200;
            String cuerpo;
            if (IDENTIDAD_CAIDA.get()) {
                codigo = 503;
                cuerpo = "{\"mensaje\":\"caido\"}";
            } else if (ruta.equals("/api/interno/auditoria")) {
                ULTIMA_AUDITORIA.set(ex.getRequestURI().getRawQuery());
                cuerpo = "[{\"origen\":\"SEGURIDAD\",\"id\":1,\"tabla\":\"USUARIO\",\"idRegistro\":\"9\",\"accion\":\"UPDATE\","
                        + "\"usuario\":\"admin\",\"fecha\":\"2099-01-01T10:00:00\",\"descripcion\":\"Datos personales actualizados\"}]";
            } else if (ruta.equals("/api/interno/suspensiones")) {
                codigo = 204;
                SUSPENSIONES.add(ex.getRequestHeaders().getFirst("X-Servicio-Token") + " " + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                cuerpo = "";
            } else if (ruta.equals("/api/interno/auditoria/tablas")) {
                cuerpo = "[\"USUARIO\"]";
            } else if (ruta.equals("/api/interno/cuentas/cedulas")) {
                cuerpo = "{\"2\":\"1700000002\",\"3\":\"1700000003\"}";
            } else if (ruta.equals("/api/interno/cuentas") && ex.getRequestMethod().equals("POST")) {
                codigo = 201;
                cuerpo = "{\"cuenta\":{\"id\":900,\"usuario\":\"nuevo.func\",\"nombreCompleto\":\"Nuevo Funcionario\","
                        + "\"correo\":\"nuevo.func@quito.ec\",\"cedula\":\"1798765432\"},\"clave\":\"Temporal#2026\",\"correoEnviado\":false}";
            } else if (ruta.matches("/api/interno/cuentas/\\d+/estado")) {
                cuerpo = "{\"id\":900,\"usuario\":\"nuevo.func\",\"nombreCompleto\":\"Nuevo Funcionario\",\"correo\":\"nuevo.func@quito.ec\",\"cedula\":\"1798765432\"}";
            } else {
                codigo = 404;
                cuerpo = "{\"mensaje\":\"no existe\"}";
            }
            byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(codigo, codigo == 204 ? -1 : bytes.length);
            if (codigo != 204) {
                ex.getResponseBody().write(bytes);
            }
            ex.close();
        });
        IDENTIDAD.start();
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", NEGOCIO::getJdbcUrl);
        r.add("spring.datasource.username", NEGOCIO::getUsername);
        r.add("spring.datasource.password", NEGOCIO::getPassword);
        r.add("app.almacenamiento.directorio", () -> EVIDENCIAS.toString());
        r.add("app.identidad.url", () -> "http://127.0.0.1:" + IDENTIDAD.getAddress().getPort());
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

    /** El catalogo es otro servicio: aqui el id del tipo se lee directo de la base compartida. */
    int idTipo(String token, String nombre) {
        return new JdbcTemplate(negocio).queryForObject("select id_tipo_incidente from tipo_incidente where nombre = ?", Integer.class, nombre);
    }

    ResultActions json(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String token, String cuerpo) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo == null ? "" : cuerpo));
    }

    int idDe(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id");
    }

    static final byte[] JPG = ImagenesDePrueba.jpeg();

    ResultActions crearReporte(String token, int idTipo, String lat, String lng) throws Exception {
        String datos = "{\"idTipoIncidente\":" + idTipo + ",\"descripcion\":\"prueba\",\"latitud\":" + lat
                + ",\"longitud\":" + lng + ",\"direccion\":\"Av. 10 de Agosto y Colon\"}";
        return mvc.perform(multipart("/api/reportes")
                .file(new MockMultipartFile("datos", "", "application/json", datos.getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("foto", "foto.jpg", "image/jpeg", JPG))
                .header("Authorization", "Bearer " + token));
    }

    long reporteNuevo(String token, String tipo) throws Exception {
        String cuerpo = crearReporte(token, idTipo(token, tipo), "-0.2000", "-78.5000")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return ((Number) JsonPath.read(cuerpo, "$.reporte.id")).longValue();
    }

    ResultActions cambiarEstado(String token, long id, String estado, boolean conFoto) throws Exception {
        MockMultipartHttpServletRequestBuilder req = multipart("/api/reportes/" + id + "/estado");
        req.param("estado", estado).param("comentario", "ok").header("Authorization", "Bearer " + token);
        if (conFoto) {
            req.file(new MockMultipartFile("foto", "solucion.jpg", "image/jpeg", JPG));
        }
        return mvc.perform(req);
    }

    ResultActions rechazar(String token, long id, String motivo, String original) throws Exception {
        MockMultipartHttpServletRequestBuilder req = multipart("/api/reportes/" + id + "/estado");
        req.param("estado", "RECHAZADO").param("comentario", "no corresponde").header("Authorization", "Bearer " + token);
        if (motivo != null) req.param("motivo", motivo);
        if (original != null) req.param("codigoOriginal", original);
        return mvc.perform(req);
    }

    ResultActions crearReporteSinFoto(String token, int idTipo) throws Exception {
        String datos = "{\"idTipoIncidente\":" + idTipo + ",\"descripcion\":\"prueba\",\"latitud\":-0.2000"
                + ",\"longitud\":-78.5000,\"direccion\":\"Av. 10 de Agosto y Colon\"}";
        return mvc.perform(multipart("/api/reportes")
                .file(new MockMultipartFile("datos", "", "application/json", datos.getBytes(StandardCharsets.UTF_8)))
                .header("Authorization", "Bearer " + token));
    }

    @Test
    void elReporteDeUnAsaltoSeDerivaALaPoliciaConPrioridadMaxima() throws Exception {
        String tk = ciudadano();

        String cuerpo = crearReporte(tk, idTipo(tk, "Robo o asalto"), "-0.2000", "-78.5000")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reporte.estado").value("REGISTRADO"))
                .andExpect(jsonPath("$.reporte.prioridad").value(1))
                .andExpect(jsonPath("$.reporte.entidad").value("POLICIA"))
                .andExpect(jsonPath("$.historial.length()").value(1))
                .andExpect(jsonPath("$.evidencias[0].tipo").value("CREACION"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        String codigo = JsonPath.read(cuerpo, "$.reporte.codigo");
        assertTrue(codigo.matches("RQ-\\d{4}-\\d{6}"), codigo);
    }

    @Test
    void unBacheLlegaSoloALaEpmmopYNoALaPolicia() throws Exception {
        long id = reporteNuevo(ciudadano(), "Bache");
        String epmmop = token("func.epmmop", "Func123*");
        String policia = token("func.policia", "Func123*");

        mvc.perform(get("/api/reportes/bandeja").header("Authorization", "Bearer " + epmmop))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + id + ")]").isNotEmpty());
        mvc.perform(get("/api/reportes/bandeja").header("Authorization", "Bearer " + policia))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + id + ")]").isEmpty());
        mvc.perform(get("/api/reportes/" + id).header("Authorization", "Bearer " + policia))
                .andExpect(status().isForbidden());
    }

    @Test
    void laBandejaPoneLasEmergenciasPrimero() throws Exception {
        String tk = ciudadano();
        reporteNuevo(tk, "Bache");
        reporteNuevo(tk, "Accidente de tránsito");   // AMT
        reporteNuevo(tk, "Semáforo dañado");
        String epmmop = token("func.epmmop", "Func123*");

        String cuerpo = mvc.perform(get("/api/reportes/bandeja").header("Authorization", "Bearer " + epmmop))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        java.util.List<Integer> prioridades = JsonPath.read(cuerpo, "$[*].prioridad");

        assertEquals(prioridades.stream().sorted().toList(), prioridades, "ordenada de mas a menos urgente");
    }

    @Test
    void noSePuedeResolverSinFotoYSiConFoto() throws Exception {
        long id = reporteNuevo(ciudadano(), "Semáforo dañado");
        String epmmop = token("func.epmmop", "Func123*");

        cambiarEstado(epmmop, id, "EN_ATENCION", false).andExpect(status().isOk())
                .andExpect(jsonPath("$.reporte.estado").value("EN_ATENCION"));
        cambiarEstado(epmmop, id, "RESUELTO", false).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("foto")));
        cambiarEstado(epmmop, id, "RESUELTO", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.reporte.estado").value("RESUELTO"))
                .andExpect(jsonPath("$.historial.length()").value(3))
                .andExpect(jsonPath("$.evidencias.length()").value(2));

        // El ciudadano ve el cambio (RF-05).
        mvc.perform(get("/api/reportes/mios").header("Authorization", "Bearer " + ciudadano()))
                .andExpect(jsonPath("$[?(@.id==" + id + ")].estado").value("RESUELTO"));
    }

    @Test
    void unCasoCerradoNoSeReabre() throws Exception {
        long id = reporteNuevo(ciudadano(), "Bache");
        String epmmop = token("func.epmmop", "Func123*");
        cambiarEstado(epmmop, id, "EN_ATENCION", false).andExpect(status().isOk());
        cambiarEstado(epmmop, id, "RESUELTO", true).andExpect(status().isOk());

        cambiarEstado(epmmop, id, "EN_ATENCION", false).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("Transicion")));
    }

    @Test
    void unFuncionarioNoPuedeCambiarReportesDeOtraEntidad() throws Exception {
        long id = reporteNuevo(ciudadano(), "Robo o asalto");

        cambiarEstado(token("func.epmmop", "Func123*"), id, "EN_REVISION", false).andExpect(status().isForbidden());
    }

    @Test
    void unReporteSinFotoOFueraDeQuitoSeRechaza() throws Exception {
        String tk = ciudadano();
        int tipo = idTipo(tk, "Bache");

        crearReporte(tk, tipo, "40.4168", "-3.7038").andExpect(status().isBadRequest());   // Madrid
        String datos = "{\"idTipoIncidente\":" + tipo + ",\"latitud\":-0.2,\"longitud\":-78.5}";
        mvc.perform(multipart("/api/reportes")
                        .file(new MockMultipartFile("datos", "", "application/json", datos.getBytes()))
                        .header("Authorization", "Bearer " + tk))
                .andExpect(status().isBadRequest());
    }

    @Test
    void soloElCiudadanoCreaReportesYSoloElFuncionarioVeLaBandeja() throws Exception {
        String epmmop = token("func.epmmop", "Func123*");

        crearReporte(epmmop, 1, "-0.2", "-78.5").andExpect(status().isForbidden());
        mvc.perform(get("/api/reportes/bandeja").header("Authorization", "Bearer " + ciudadano()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/reportes/mios")).andExpect(status().isUnauthorized());
    }

    @Test
    void solo_el_dueno_y_su_entidad_descargan_la_foto() throws Exception {
        String tk = ciudadano();
        long id = reporteNuevo(tk, "Bache");
        String cuerpo = mvc.perform(get("/api/reportes/" + id).header("Authorization", "Bearer " + tk))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        int idEvidencia = JsonPath.read(cuerpo, "$.evidencias[0].id");
        String url = "/api/reportes/" + id + "/evidencias/" + idEvidencia + "/archivo";

        mvc.perform(get(url).header("Authorization", "Bearer " + tk)).andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"));
        mvc.perform(get(url).header("Authorization", "Bearer " + token("func.epmmop", "Func123*")))
                .andExpect(status().isOk());
        mvc.perform(get(url).header("Authorization", "Bearer " + token("func.policia", "Func123*")))
                .andExpect(status().isForbidden());
    }

    @Test
    void elAdministradorVeEstadisticas() throws Exception {
        reporteNuevo(ciudadano(), "Bache");

        mvc.perform(get("/api/admin/estadisticas").header("Authorization", "Bearer " + token("admin", "Admin123*")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").isNumber())
                .andExpect(jsonPath("$.porTipo.Bache").isNumber());
    }

    @Test
    void unaEmergenciaSePuedeEnviarSinFotoYAdjuntarlaDespues() throws Exception {
        String tk = ciudadano();

        String cuerpo = crearReporteSinFoto(tk, idTipo(tk, "Robo o asalto")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.reporte.esEmergencia").value(true))
                .andExpect(jsonPath("$.evidencias.length()").value(0))
                .andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(cuerpo, "$.reporte.id");

        mvc.perform(multipart("/api/reportes/" + id + "/foto")
                        .file(new MockMultipartFile("foto", "foto.jpg", "image/jpeg", JPG))
                        .header("Authorization", "Bearer " + tk))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evidencias.length()").value(1));
        // solo una vez
        mvc.perform(multipart("/api/reportes/" + id + "/foto")
                        .file(new MockMultipartFile("foto", "foto.jpg", "image/jpeg", JPG))
                        .header("Authorization", "Bearer " + tk))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unReporteQueNoEsEmergenciaSigueExigiendoLaFoto() throws Exception {
        String tk = ciudadano();

        crearReporteSinFoto(tk, idTipo(tk, "Bache")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("foto")));
    }

    @Test
    void unArchivoQueNoEsUnaImagenSeRechaza() throws Exception {
        String tk = ciudadano();
        String datos = "{\"idTipoIncidente\":" + idTipo(tk, "Bache") + ",\"latitud\":-0.2000,\"longitud\":-78.5000}";

        mvc.perform(multipart("/api/reportes")
                        .file(new MockMultipartFile("datos", "", "application/json", datos.getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("foto", "x.jpg", "image/jpeg", new byte[]{1, 2, 3}))
                        .header("Authorization", "Bearer " + tk))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("imagen")));
    }

    @Test
    void rechazarUnReporteExigeElMotivo() throws Exception {
        long id = reporteNuevo(ciudadano(), "Semáforo dañado");
        String epmmop = token("func.epmmop", "Func123*");

        // sin comentario (el ayudante cambiarEstado siempre manda uno, por eso se arma aparte)
        mvc.perform(multipart("/api/reportes/" + id + "/estado").param("estado", "RECHAZADO")
                        .header("Authorization", "Bearer " + epmmop))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("motivo")));
        // sin decir si es falso o duplicado tampoco
        rechazar(epmmop, id, null, null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("falso o por duplicado")));
        // con motivo si se puede
        rechazar(epmmop, id, "FALSO", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.reporte.estado").value("RECHAZADO"));
    }

    @Test
    void elAvisoDeDuplicadosCuentaLosReportesAbiertosCercanos() throws Exception {
        String tk = ciudadano();
        int tipo = idTipo(tk, "Bache");
        crearReporte(tk, tipo, "-0.2100", "-78.4900").andExpect(status().isCreated());

        mvc.perform(get("/api/reportes/cercanos").param("idTipoIncidente", String.valueOf(tipo))
                        .param("latitud", "-0.2101").param("longitud", "-78.4901")
                        .header("Authorization", "Bearer " + tk))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cantidad").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        mvc.perform(get("/api/reportes/cercanos").param("idTipoIncidente", String.valueOf(tipo))
                        .param("latitud", "-0.3000").param("longitud", "-78.3000")
                        .header("Authorization", "Bearer " + tk))
                .andExpect(jsonPath("$.cantidad").value(0));
    }

    @Test
    void unaEmergenciaSinTomarPasaASinRespuestaTrasUnaHora() throws Exception {
        String tk = ciudadano();
        long id = reporteNuevo(tk, "Robo o asalto");
        // recien creado: todavia dentro del plazo de 1 hora
        mvc.perform(get("/api/reportes/mios").header("Authorization", "Bearer " + tk))
                .andExpect(jsonPath("$[?(@.id==" + id + ")].sinRespuesta").value(false));

        // se envejece el reporte 2 horas directamente en la base
        // el disparador de la base impide cambiar fecha_creacion (protege el registro): se apaga solo un instante
        try (var c = negocio.getConnection(); var st = c.createStatement()) {
            st.execute("alter table reporte disable trigger trg_reporte_antes_actualizar");
            try {
                st.executeUpdate("update reporte set fecha_creacion = now() - interval '2 hours' where id_reporte = " + id);
            } finally {
                st.execute("alter table reporte enable trigger trg_reporte_antes_actualizar");
            }
        }
        mvc.perform(get("/api/reportes/mios").header("Authorization", "Bearer " + tk))
                .andExpect(jsonPath("$[?(@.id==" + id + ")].sinRespuesta").value(true));
    }

    @Test
    void laAuditoriaSoloMuestraLosUltimos100RegistrosYRechazaTablasQueNoTienenHistorial() throws Exception {
        String admin = admin();
        mvc.perform(get("/api/admin/auditoria").param("pagina", "99").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagina").value(org.hamcrest.Matchers.lessThanOrEqualTo(4)))
                .andExpect(jsonPath("$.items.length()").value(org.hamcrest.Matchers.lessThanOrEqualTo(20)));
        mvc.perform(get("/api/admin/auditoria/historial").param("origen", "NEGOCIO").param("tabla", "REPORTE; DROP TABLE reporte")
                        .param("idRegistro", "1").header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/auditoria/historial").param("origen", "NEGOCIO").param("tabla", "ENTIDAD")
                        .param("idRegistro", "no-numero").header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------ lo propio de la separacion en servicios

    @Test
    void laFichaDeNegocioSeCreaLaPrimeraVezQueLaPersonaLlegaConSuToken() throws Exception {
        String nuevo = tokenDe(7001, "persona.nueva", "Persona Nueva", "persona.nueva@x.ec", "CIUDAD");
        Integer antes = new JdbcTemplate(negocio).queryForObject(
                "select count(*) from usuario where id_usuario_seguridad = 7001", Integer.class);
        assertEquals(0, antes);

        long id = reporteNuevo(nuevo, "Bache");

        String correo = new JdbcTemplate(negocio).queryForObject(
                "select u.correo from usuario u join reporte r on r.id_ciudadano = u.id_usuario where r.id_reporte = ?", String.class, id);
        assertEquals("persona.nueva@x.ec", correo, "la ficha se armo con los datos del token, sin preguntarle a identidad");
        mvc.perform(get("/api/reportes/mios").header("Authorization", "Bearer " + nuevo))
                .andExpect(jsonPath("$[?(@.id==" + id + ")]").isNotEmpty());
    }

    @Test
    void unTokenFirmadoConOtroSecretoSeRechaza() throws Exception {
        String ajeno = new JwtService(new ec.edu.espe.alertaquito.config.AppProperties(
                new ec.edu.espe.alertaquito.config.AppProperties.Jwt("otro-secreto-que-nadie-conoce-0123456789", 60), null, null, null))
                .generar(new UsuarioAutenticado(null, 4, "ciudadano.demo", "Ciudadano", "c@x.ec", java.util.Set.of("CIUDAD"), false));
        mvc.perform(get("/api/reportes/mios").header("Authorization", "Bearer " + ajeno)).andExpect(status().isUnauthorized());
    }

    @Test
    void unTipoNuevoDelCatalogoDerivaSusReportesALaEntidadNueva() throws Exception {
        // El catalogo es otro servicio que escribe en esta misma base: aqui se simula su trabajo con SQL.
        JdbcTemplate sql = new JdbcTemplate(negocio);
        String sufijo = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        sql.update("insert into entidad (codigo, nombre) values (?, ?)", "N" + sufijo, "Entidad nueva " + sufijo);
        sql.update("insert into tipo_incidente (id_entidad, nombre, prioridad_base, es_emergencia) "
                + "select id_entidad, ?, 1, true from entidad where codigo = ?", "Fuga de gas " + sufijo, "N" + sufijo);

        String tk = ciudadano();
        crearReporte(tk, idTipo(tk, "Fuga de gas " + sufijo), "-0.2000", "-78.5000").andExpect(status().isCreated())
                .andExpect(jsonPath("$.reporte.entidad").value("N" + sufijo))
                .andExpect(jsonPath("$.reporte.prioridad").value(1));
    }

    @Test
    void laAuditoriaJuntaLaBaseDeNegocioConLaQueDevuelveIdentidad() throws Exception {
        String admin = admin();
        String sufijo = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        try (Connection c = negocio.getConnection(); var st = c.createStatement()) {
            // igual que la app: el trigger lee quien hizo el cambio con set_config
            st.execute("select set_config('app.usuario', 'admin', false)");
            st.executeUpdate("insert into entidad (codigo, nombre) values ('A" + sufijo + "', 'Auditada " + sufijo + "')");
            st.executeUpdate("update entidad set nombre = 'Auditada y renombrada " + sufijo + "' where codigo = 'A" + sufijo + "'");
            st.execute("select set_config('app.usuario', '', false)");
        }
        int idEntidad = new JdbcTemplate(negocio).queryForObject("select id_entidad from entidad where codigo = ?", Integer.class, "A" + sufijo);

        String cuerpo = mvc.perform(get("/api/admin/auditoria").param("tabla", "ENTIDAD").param("usuario", "admin")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tablas").isArray())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        java.util.List<String> acciones = JsonPath.read(cuerpo, "$.items[?(@.idRegistro=='" + idEntidad + "')].accion");
        assertTrue(acciones.contains("INSERT") && acciones.contains("UPDATE"), acciones.toString());
        // el filtro llega a identidad codificado UNA sola vez (un % que se duplica hace que no encuentre nada)
        mvc.perform(get("/api/admin/auditoria").param("tabla", "USUARIO").param("accion", "UPDATE").param("usuario", "adm in")
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk());
        assertEquals("limite=100&tabla=USUARIO&accion=UPDATE&usuario=%25adm%20in%25", ULTIMA_AUDITORIA.get());
        // el reenvio del token: identidad recibio el del administrador, no uno propio
        assertTrue(ULTIMA.get().endsWith("Bearer " + admin), ULTIMA.get());

        // la parte de seguridad viene de identidad, ya mezclada con la de negocio
        mvc.perform(get("/api/admin/auditoria").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.items[?(@.origen=='SEGURIDAD')]").isNotEmpty())
                .andExpect(jsonPath("$.items[?(@.origen=='NEGOCIO')]").isNotEmpty())
                .andExpect(jsonPath("$.tablas[?(@=='USUARIO')]").isNotEmpty());

        String hist = mvc.perform(get("/api/admin/auditoria/historial").param("origen", "NEGOCIO").param("tabla", "ENTIDAD")
                        .param("idRegistro", String.valueOf(idEntidad)).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(java.util.List.of("INSERT", "UPDATE"), JsonPath.read(hist, "$[*].operacion"));
    }

    @Test
    void siIdentidadNoResponde_laAuditoriaAvisaEnVezDeMostrarseIncompleta() throws Exception {
        IDENTIDAD_CAIDA.set(true);
        try {
            mvc.perform(get("/api/admin/auditoria").header("Authorization", "Bearer " + admin()))
                    .andExpect(status().isServiceUnavailable());
        } finally {
            IDENTIDAD_CAIDA.set(false);
        }
    }

    @Test
    void elListadoDeFuncionariosTraeLaCedulaDesdeIdentidad() throws Exception {
        mvc.perform(get("/api/admin/funcionarios").header("Authorization", "Bearer " + admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.usuario=='func.epmmop')].cedula").value("1700000002"))
                .andExpect(jsonPath("$[?(@.usuario=='func.policia')].cedula").value("1700000003"));
        mvc.perform(get("/api/admin/funcionarios").header("Authorization", "Bearer " + ciudadano()))
                .andExpect(status().isForbidden());
    }

    @Test
    void elAdministradorRegistraYDaDeBajaAUnFuncionarioConLaCuentaEnIdentidad() throws Exception {
        String admin = admin();
        String cuerpo = "{\"nombreCompleto\":\"Nuevo Funcionario\",\"cedula\":\"1798765432\",\"correo\":\"nuevo.func@quito.ec\","
                + "\"usuario\":\"nuevo.func\",\"idEntidad\":3,\"cargo\":\"Tecnico\"}";

        String respuesta = json(post("/api/admin/funcionarios"), admin, cuerpo).andExpect(status().isCreated())
                .andExpect(jsonPath("$.funcionario.entidadCodigo").value("EEQ"))
                .andExpect(jsonPath("$.funcionario.cedula").value("1798765432"))
                .andExpect(jsonPath("$.passwordTemporal").value("Temporal#2026"))
                .andExpect(jsonPath("$.correoEnviado").value(false))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        int idFuncionario = JsonPath.read(respuesta, "$.funcionario.id");
        assertTrue(ULTIMA.get().startsWith("POST /api/interno/cuentas"), ULTIMA.get());

        // El trigger de FUNCIONARIO guardo QUIEN lo hizo (set_config), no el usuario tecnico.
        String quien = new JdbcTemplate(negocio).queryForObject(
                "select usuario_accion from auditoria where nombre_tabla='FUNCIONARIO' and id_registro=? order by id_auditoria desc limit 1",
                String.class, idFuncionario);
        assertEquals("admin", quien);
        // La ficha quedo ligada al id de la cuenta que devolvio identidad.
        assertEquals(1, new JdbcTemplate(negocio).queryForObject(
                "select count(*) from usuario where id_usuario_seguridad = 900 and usuario = 'nuevo.func'", Integer.class));

        json(post("/api/admin/funcionarios"), ciudadano(), cuerpo).andExpect(status().isForbidden());

        mvc.perform(delete("/api/admin/funcionarios/" + idFuncionario).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertTrue(ULTIMA.get().startsWith("PATCH /api/interno/cuentas/900/estado"), "primero se corta el acceso en identidad: " + ULTIMA.get());
        assertEquals("I", new JdbcTemplate(negocio).queryForObject(
                "select estado from funcionario where id_funcionario = ?", String.class, idFuncionario));
    }

    // ------------------------------------------------------------ RF-21, RF-26 y RNF-08 (documento de requisitos)

    @Test
    void unDuplicadoSeRechazaIndicandoElCodigoDelReporteOriginal() throws Exception {
        String tk = ciudadano();
        long original = reporteNuevo(tk, "Bache");
        long copia = reporteNuevo(tk, "Bache");
        String codigoOriginal = JsonPath.read(mvc.perform(get("/api/reportes/" + original).header("Authorization", "Bearer " + tk))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.reporte.codigo");
        String epmmop = token("func.epmmop", "Func123*");

        rechazar(epmmop, copia, "DUPLICADO", null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("código del reporte original")));
        rechazar(epmmop, copia, "DUPLICADO", "RQ-0000-999999").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("No existe")));
        rechazar(epmmop, copia, "DUPLICADO", codigoOriginal).andExpect(status().isOk())
                .andExpect(jsonPath("$.reporte.estado").value("RECHAZADO"));

        JdbcTemplate sql = new JdbcTemplate(negocio);
        assertEquals(original, sql.queryForObject("select id_reporte_original from reporte where id_reporte = ?", Long.class, copia));
        assertEquals("DUPLICADO", sql.queryForObject("select motivo_rechazo from reporte where id_reporte = ?", String.class, copia));
    }

    @Test
    void alTercerReporteFalsoSeSuspendeLaCuentaYSeAvisaAIdentidad() throws Exception {
        String persona = tokenDe(8801, "falsario", "Persona Falsa", "falsario@x.ec", "CIUDAD");
        String policia = token("func.policia", "Func123*");
        SUSPENSIONES.clear();

        for (int i = 1; i <= 3; i++) {
            long id = reporteNuevo(persona, "Robo o asalto");
            rechazar(policia, id, "FALSO", null).andExpect(status().isOk());
            if (i < 3) {
                assertTrue(SUSPENSIONES.isEmpty(), "con " + i + " falsos todavia no se suspende");
            }
        }

        assertEquals(1, SUSPENSIONES.size(), SUSPENSIONES.toString());
        assertTrue(SUSPENSIONES.get(0).startsWith("solo-desarrollo-token-entre-servicios-cambiar-32 "), "viaja el secreto entre servicios");
        assertTrue(SUSPENSIONES.get(0).contains("\"idUsuario\":8801") && SUSPENSIONES.get(0).contains("\"cantidad\":3"), SUSPENSIONES.get(0));
    }

    @Test
    void losDuplicadosNoCuentanComoFalsos() throws Exception {
        String persona = tokenDe(8802, "duplicador", "Persona Repetida", "dup@x.ec", "CIUDAD");
        String policia = token("func.policia", "Func123*");
        long original = reporteNuevo(persona, "Robo o asalto");
        String codigo = JsonPath.read(mvc.perform(get("/api/reportes/" + original).header("Authorization", "Bearer " + persona))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.reporte.codigo");
        SUSPENSIONES.clear();

        for (int i = 0; i < 4; i++) {
            long copia = reporteNuevo(persona, "Robo o asalto");
            rechazar(policia, copia, "DUPLICADO", codigo).andExpect(status().isOk());
        }

        assertTrue(SUSPENSIONES.isEmpty());
    }

    @Test
    void todoIntentoDeAccesoNoAutorizadoAUnReporteQuedaEnLaAuditoria() throws Exception {
        long id = reporteNuevo(ciudadano(), "Robo o asalto");
        String curioso = tokenDe(8803, "curioso", "Persona Curiosa", "curioso@x.ec", "CIUDAD");
        String epmmop = token("func.epmmop", "Func123*");
        String admin = admin();

        mvc.perform(get("/api/reportes/" + id).header("Authorization", "Bearer " + curioso)).andExpect(status().isForbidden());
        mvc.perform(get("/api/reportes/" + id).header("Authorization", "Bearer " + epmmop)).andExpect(status().isForbidden());
        cambiarEstado(epmmop, id, "EN_REVISION", false).andExpect(status().isForbidden());

        // el rastro sobrevive aunque la solicitud termino en error y se deshizo su transaccion
        String cuerpo = mvc.perform(get("/api/admin/auditoria").param("accion", "ACCESO_DENEGADO").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        java.util.List<String> usuarios = JsonPath.read(cuerpo, "$.items[?(@.idRegistro=='" + id + "')].usuario");
        assertTrue(usuarios.contains("curioso") && usuarios.stream().filter("func.epmmop"::equals).count() >= 2, usuarios.toString());
        java.util.List<String> detalles = JsonPath.read(cuerpo, "$.items[?(@.idRegistro=='" + id + "')].descripcion");
        assertTrue(detalles.stream().anyMatch(d -> d.contains("otra entidad")), detalles.toString());
    }
}
