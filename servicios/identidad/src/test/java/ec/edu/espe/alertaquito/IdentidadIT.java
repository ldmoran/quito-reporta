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

import ec.edu.espe.alertaquito.service.CorreoService;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
 * Integracion del servicio de IDENTIDAD: un Postgres real con reset_seguridad.sql (usuarios de prueba y triggers) y HTTP
 * real contra los controladores. Esta es la unica base que toca este servicio. Necesita Docker.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class IdentidadIT {

    static final PostgreSQLContainer<?> SEGURIDAD = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("seg");

    static {
        SEGURIDAD.start();
        try {
            String sql = new String(IdentidadIT.class.getResourceAsStream("/reset_seguridad.sql").readAllBytes(), StandardCharsets.UTF_8);
            try (Connection c = DriverManager.getConnection(SEGURIDAD.getJdbcUrl(), SEGURIDAD.getUsername(), SEGURIDAD.getPassword())) {
                c.createStatement().execute(sql);
            }
        } catch (IOException | SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.seguridad-datasource.url", SEGURIDAD::getJdbcUrl);
        r.add("spring.seguridad-datasource.username", SEGURIDAD::getUsername);
        r.add("spring.seguridad-datasource.password", SEGURIDAD::getPassword);
        // Estas pruebas hacen decenas de solicitudes seguidas desde la misma IP: el limite se sube a un valor
        // inalcanzable. El limite en si se prueba aparte (LimiteSolicitudesFilterTest).
        r.add("app.limites.general-por-minuto", () -> "1000000");
        r.add("app.limites.cuentas-por-minuto", () -> "1000000");
        r.add("app.limites.reportes-por-hora", () -> "1000000");
        r.add("app.limites.login-por-minuto", () -> "1000000");
    }

    /** El correo se simula: asi la prueba puede leer el enlace de restablecimiento que se habria enviado. */
    @MockBean CorreoService correo;

    @Autowired MockMvc mvc;

    // ------------------------------------------------------------ ayudas

    ResultActions login(String usuario, String clave) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"usuario\":\"" + usuario + "\",\"password\":\"" + clave + "\"}"));
    }

    String token(String usuario, String clave) throws Exception {
        String cuerpo = login(usuario, clave).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(cuerpo, "$.token");
    }

    String ciudadano() throws Exception {
        return token("ciudadano.demo", "Ciud123*");
    }

    String admin() throws Exception {
        return token("admin", "Admin123*");
    }

    String registrarCiudadano(String usuario) throws Exception {
        String cuerpo = "{\"nombreCompleto\":\"Persona " + usuario + "\",\"cedula\":\"1712345678\",\"correo\":\""
                + usuario + "@x.ec\",\"usuario\":\"" + usuario + "\",\"password\":\"Clave1234*\"}";
        mvc.perform(post("/api/auth/registro").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isCreated());
        return usuario;
    }

    ResultActions json(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String token, String cuerpo) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo == null ? "" : cuerpo));
    }

    ResultActions cambiarPassword(String token, String actual, String nueva) throws Exception {
        return mvc.perform(post("/api/auth/cambiar-password").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"passwordActual\":\"" + actual + "\",\"passwordNueva\":\"" + nueva + "\"}"));
    }

    String enlaceEnviado() {
        ArgumentCaptor<String> enlace = ArgumentCaptor.forClass(String.class);
        verify(correo, org.mockito.Mockito.atLeastOnce()).enviarRestablecimiento(anyString(), anyString(), anyString(), enlace.capture(), anyInt());
        return enlace.getValue();
    }

    ResultActions olvide(String identificador) throws Exception {
        return mvc.perform(post("/api/auth/olvide-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identificador\":\"" + identificador + "\"}"));
    }

    ResultActions restablecer(String token, String clave) throws Exception {
        return mvc.perform(post("/api/auth/restablecer-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"passwordNueva\":\"" + clave + "\"}"));
    }

    String cuerpoCuenta(String usuario, String password) {
        return "{\"nombreCompleto\":\"Funcionario " + usuario + "\",\"cedula\":\"1711111111\",\"correo\":\"" + usuario
                + "@quito.ec\",\"usuario\":\"" + usuario + "\"" + (password == null ? "" : ",\"password\":\"" + password + "\"")
                + ",\"perfil\":\"FUNCIO\"}";
    }

    @Test
    void laPoliticaDeContrasenasSeAplicaEnRegistroYEnCambioDeClave() throws Exception {
        String sufijo = UUID.randomUUID().toString().substring(0, 6);
        String[] debiles = {"corta1*", "sinmayuscula1*", "SINMINUSCULA1*", "SinNumeros*", "SinSimbolo123", "Con Espacio1*"};

        for (String clave : debiles) {
            String cuerpo = "{\"nombreCompleto\":\"Persona Debil\",\"cedula\":\"1712345678\",\"correo\":\"d" + sufijo
                    + "@x.ec\",\"usuario\":\"debil" + sufijo + "\",\"password\":\"" + clave + "\"}";
            mvc.perform(post("/api/auth/registro").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("contraseña")));
        }

        // El usuario no puede estar dentro de la clave.
        String conUsuario = "{\"nombreCompleto\":\"Persona\",\"cedula\":\"1712345678\",\"correo\":\"u" + sufijo
                + "@x.ec\",\"usuario\":\"carlos" + sufijo + "\",\"password\":\"Carlos" + sufijo + "2026*\"}";
        mvc.perform(post("/api/auth/registro").contentType(MediaType.APPLICATION_JSON).content(conUsuario))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("nombre de usuario")));

        // Al cambiar la clave rige la misma politica.
        String usuario = registrarCiudadano("pol" + sufijo);
        String tk = token(usuario, "Clave1234*");
        cambiarPassword(tk, "Clave1234*", "debil").andExpect(status().isBadRequest());
        cambiarPassword(tk, "Clave1234*", "SinSimbolo123").andExpect(status().isBadRequest());
        cambiarPassword(tk, "Clave1234*", "Otra.Clave2026").andExpect(status().isOk());
    }

    @Test
    void unUsuarioQueOlvidoSuClaveRecuperaElAccesoPorCorreoYDesbloqueaLaCuenta() throws Exception {
        String usuario = registrarCiudadano("olv" + UUID.randomUUID().toString().substring(0, 6));
        // la bloquea con 3 intentos fallidos
        for (int i = 0; i < 3; i++) login(usuario, "mala" + i);
        login(usuario, "Clave1234*").andExpect(status().isLocked());

        olvide(usuario).andExpect(status().isAccepted());
        String enlace = enlaceEnviado();
        assertTrue(enlace.contains("/restablecer?token="), enlace);
        String token = enlace.substring(enlace.indexOf("token=") + 6);

        // una clave debil se rechaza y el enlace sigue sirviendo
        restablecer(token, "debil").andExpect(status().isBadRequest());
        restablecer(token, "NuevaClave2026*").andExpect(status().isOk());

        login(usuario, "Clave1234*").andExpect(status().isUnauthorized());           // la anterior ya no sirve
        login(usuario, "NuevaClave2026*").andExpect(status().isOk());                 // y la cuenta quedo desbloqueada
        restablecer(token, "OtraClave2026*").andExpect(status().isBadRequest());     // el enlace sirve una sola vez
    }

    @Test
    void laSolicitudNoRevelaSiLaCuentaExisteYAceptaUsuarioOCorreo() throws Exception {
        String usuario = registrarCiudadano("cor" + UUID.randomUUID().toString().substring(0, 6));

        String existente = olvide(usuario).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String inexistente = olvide("nadie.existe.jamas").andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(existente, inexistente, "misma respuesta exista o no la cuenta");

        org.mockito.Mockito.reset(correo);
        olvide(usuario + "@x.ec").andExpect(status().isAccepted());   // por correo (el registro usa usuario@x.ec)
        verify(correo).enviarRestablecimiento(eq(usuario + "@x.ec"), anyString(), eq(usuario), anyString(), eq(30));
        org.mockito.Mockito.reset(correo);
        olvide("nadie.existe.jamas");
        verify(correo, never()).enviarRestablecimiento(any(), any(), any(), any(), anyInt());
    }

    @Test
    void unEnlaceNuevoAnulaAlAnteriorYUnTokenFalsoSeRechaza() throws Exception {
        String usuario = registrarCiudadano("anu" + UUID.randomUUID().toString().substring(0, 6));
        org.mockito.Mockito.reset(correo);

        olvide(usuario);
        String primero = enlaceEnviado();
        org.mockito.Mockito.reset(correo);
        olvide(usuario);
        String segundo = enlaceEnviado();
        assertNotEquals(primero, segundo);

        restablecer(primero.substring(primero.indexOf("token=") + 6), "NuevaClave2026*").andExpect(status().isBadRequest());
        restablecer("token-inventado", "NuevaClave2026*").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("no es válido")));
        restablecer(segundo.substring(segundo.indexOf("token=") + 6), "NuevaClave2026*").andExpect(status().isOk());
    }

    @Test
    void sePuedeUsarElEnlaceSinSesionYElLimiteDeSolicitudesEvitaElAbuso() throws Exception {
        String usuario = registrarCiudadano("lim" + UUID.randomUUID().toString().substring(0, 6));
        org.mockito.Mockito.reset(correo);

        for (int i = 0; i < 6; i++) olvide(usuario).andExpect(status().isAccepted());

        verify(correo, org.mockito.Mockito.times(3)).enviarRestablecimiento(anyString(), anyString(), eq(usuario), anyString(), anyInt());
    }

    @Test
    void tresClavesMalasBloqueanAlUsuarioYSoloElAdministradorLoDesbloquea() throws Exception {
        String usuario = registrarCiudadano("bloq" + UUID.randomUUID().toString().substring(0, 6));

        login(usuario, "mala1").andExpect(status().isUnauthorized());
        login(usuario, "mala2").andExpect(status().isUnauthorized());
        login(usuario, "mala3").andExpect(status().isLocked());
        login(usuario, "Clave1234*").andExpect(status().isLocked());   // ni con la clave correcta

        mvc.perform(post("/api/admin/usuarios/" + usuario + "/desbloquear")
                        .header("Authorization", "Bearer " + ciudadano()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/usuarios/" + usuario + "/desbloquear")
                        .header("Authorization", "Bearer " + admin()))
                .andExpect(status().isNoContent());
        login(usuario, "Clave1234*").andExpect(status().isOk());
    }

    @Test
    void elAdministradorRestableceLaClaveDeUnUsuario() throws Exception {
        String admin = admin();
        String usuario = registrarCiudadano("olvido" + UUID.randomUUID().toString().substring(0, 6));

        String respuesta = mvc.perform(post("/api/admin/usuarios/" + usuario + "/restablecer-password")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario").value(usuario))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String temporal = JsonPath.read(respuesta, "$.passwordTemporal");

        login(usuario, "Clave1234*").andExpect(status().isUnauthorized());   // la anterior ya no sirve
        login(usuario, temporal).andExpect(status().isOk()).andExpect(jsonPath("$.debeCambiarPassword").value(true));
        mvc.perform(post("/api/admin/usuarios/" + usuario + "/restablecer-password")
                        .header("Authorization", "Bearer " + ciudadano()))
                .andExpect(status().isForbidden());
    }

    @Test
    void elRegistroSinCorreoDisponibleDejaLaCuentaVerificadaYPuedeEntrar() throws Exception {
        String usuario = "verif" + System.nanoTime() % 100000;
        String cuerpo = "{\"nombreCompleto\":\"Persona Verif\",\"cedula\":\"1712345678\",\"correo\":\"" + usuario
                + "@x.ec\",\"usuario\":\"" + usuario + "\",\"password\":\"Segura#2026ab\"}";

        mvc.perform(post("/api/auth/registro").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isCreated());

        // el CorreoService de la prueba esta simulado y "no habilitado": la cuenta se da por verificada
        login(usuario, "Segura#2026ab").andExpect(status().isOk());
    }

    // ------------------------------------------------------------ lo que reportes le pide a identidad

    @Test
    void elLoginEmiteUnTokenSinFichaDeNegocioYConElCorreo() throws Exception {
        String cuerpo = login("ciudadano.demo", "Ciud123*").andExpect(status().isOk())
                .andExpect(jsonPath("$.perfiles[0]").value("CIUDAD"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        // Los demas servicios verifican este mismo token con el mismo secreto: debe traer lo que ellos necesitan.
        String[] partes = JsonPath.<String>read(cuerpo, "$.token").split("\\.");
        String claims = new String(java.util.Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8);
        assertEquals("ciudadano.demo", JsonPath.read(claims, "$.sub"));
        assertEquals("ciudadano@alertaquito.ec", JsonPath.read(claims, "$.cor"));
        assertEquals(4, (int) JsonPath.read(claims, "$.sid"));
        assertThrows(com.jayway.jsonpath.PathNotFoundException.class, () -> JsonPath.read(claims, "$.uid"));
    }

    @Test
    void elAdministradorCreaUnaCuentaConClaveTemporalYLaEdita() throws Exception {
        String admin = admin();
        String usuario = "cta" + UUID.randomUUID().toString().substring(0, 6);

        String creada = json(post("/api/interno/cuentas"), admin, cuerpoCuenta(usuario, null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.cuenta.usuario").value(usuario))
                .andExpect(jsonPath("$.clave").isNotEmpty())
                .andExpect(jsonPath("$.correoEnviado").value(false))   // el correo esta simulado
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        int id = JsonPath.read(creada, "$.cuenta.id");
        String clave = JsonPath.read(creada, "$.clave");
        verify(correo).enviarCredenciales(eq(usuario + "@quito.ec"), anyString(), eq(usuario), eq(clave));

        json(put("/api/interno/cuentas/" + id), admin, "{\"nombreCompleto\":\"Nombre Corregido\",\"cedula\":\"1722222222\",\"correo\":\"nuevo."
                + usuario + "@quito.ec\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario").value(usuario))
                .andExpect(jsonPath("$.cedula").value("1722222222"));
        mvc.perform(get("/api/interno/cuentas/cedulas").param("ids", id + ",1").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.['" + id + "']").value("1722222222"))
                .andExpect(jsonPath("$.['1']").value("1700000001"));
    }

    @Test
    void laBajaCortaElAccesoYLaAltaLoDevuelve() throws Exception {
        String admin = admin();
        String usuario = "baj" + UUID.randomUUID().toString().substring(0, 6);
        String creada = json(post("/api/interno/cuentas"), admin, cuerpoCuenta(usuario, null)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        int id = JsonPath.read(creada, "$.cuenta.id");
        String clave = JsonPath.read(creada, "$.clave");
        login(usuario, clave).andExpect(status().isOk()).andExpect(jsonPath("$.debeCambiarPassword").value(true));

        json(patch("/api/interno/cuentas/" + id + "/estado"), admin, "{\"activo\":false}").andExpect(status().isOk());
        login(usuario, clave).andExpect(status().isForbidden());
        json(patch("/api/interno/cuentas/" + id + "/estado"), admin, "{\"activo\":true}").andExpect(status().isOk());
        login(usuario, clave).andExpect(status().isOk());
    }

    @Test
    void siFallaLaDesignacionReportesDeshaceLaCuentaCreada() throws Exception {
        String admin = admin();
        String usuario = "del" + UUID.randomUUID().toString().substring(0, 6);
        int id = JsonPath.read(json(post("/api/interno/cuentas"), admin, cuerpoCuenta(usuario, null)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.cuenta.id");

        mvc.perform(delete("/api/interno/cuentas/" + id).header("Authorization", "Bearer " + admin)).andExpect(status().isNoContent());
        mvc.perform(get("/api/interno/cuentas/" + id).header("Authorization", "Bearer " + admin)).andExpect(status().isNotFound());
        login(usuario, "cualquiera").andExpect(status().isUnauthorized());
    }

    @Test
    void elAdministradorNoPuedeAsignarUnaClaveDebilNiRepetirUsuarioOCorreo() throws Exception {
        String admin = admin();
        String usuario = "dbl" + UUID.randomUUID().toString().substring(0, 6);

        json(post("/api/interno/cuentas"), admin, cuerpoCuenta(usuario, "12345678")).andExpect(status().isBadRequest());
        login(usuario, "12345678").andExpect(status().isUnauthorized());   // no se creo nada

        json(post("/api/interno/cuentas"), admin, cuerpoCuenta("admin", null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("ya esta en uso")));
        String otro = "otro" + UUID.randomUUID().toString().substring(0, 6);
        json(post("/api/interno/cuentas"), admin, cuerpoCuenta(otro, null).replace(otro + "@quito.ec", "admin@alertaquito.ec"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.containsString("ya esta registrado")));
    }

    @Test
    void lasCuentasYLaAuditoriaInternaSonSoloParaElAdministrador() throws Exception {
        String ciud = ciudadano();
        json(post("/api/interno/cuentas"), ciud, cuerpoCuenta("hack", null)).andExpect(status().isForbidden());
        mvc.perform(get("/api/interno/auditoria").header("Authorization", "Bearer " + ciud)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/usuarios").header("Authorization", "Bearer " + ciud)).andExpect(status().isForbidden());
        mvc.perform(get("/api/interno/cuentas/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void elBuscadorEncuentraUsuariosPorNombreOCorreo() throws Exception {
        String admin = admin();
        mvc.perform(get("/api/admin/usuarios").param("q", "epmmop").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.usuario=='func.epmmop')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.usuario=='func.policia')]").isEmpty());
    }

    @Test
    void laAuditoriaDeSeguridadMuestraQuienHizoElCambioYElHistorial() throws Exception {
        String admin = admin();
        String usuario = "aud" + UUID.randomUUID().toString().substring(0, 6);
        int id = JsonPath.read(json(post("/api/interno/cuentas"), admin, cuerpoCuenta(usuario, null)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.cuenta.id");
        json(put("/api/interno/cuentas/" + id), admin, "{\"nombreCompleto\":\"Otro Nombre\",\"cedula\":\"1711111111\",\"correo\":\""
                + usuario + "@quito.ec\"}").andExpect(status().isOk());

        String cuerpo = mvc.perform(get("/api/interno/auditoria").param("tabla", "USUARIO").param("usuario", "%admin%")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        java.util.List<String> acciones = JsonPath.read(cuerpo, "$[?(@.idRegistro=='" + id + "')].accion");
        assertTrue(acciones.contains("INSERT") && acciones.contains("UPDATE"), acciones.toString());
        java.util.List<String> origenes = JsonPath.read(cuerpo, "$[*].origen");
        assertTrue(origenes.stream().allMatch("SEGURIDAD"::equals));
        java.util.List<String> sinComentario = JsonPath.read(cuerpo, "$[?(@.descripcion==null)].tabla");
        assertTrue(sinComentario.isEmpty(), "filas sin comentario: " + sinComentario);

        mvc.perform(get("/api/interno/auditoria/tablas").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@=='USUARIO')]").isNotEmpty());
        mvc.perform(get("/api/interno/auditoria/historial").param("tabla", "USUARIO").param("idRegistro", String.valueOf(id))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));
        mvc.perform(get("/api/interno/auditoria/historial").param("tabla", "USUARIO; DROP TABLE usuario").param("idRegistro", "1")
                        .header("Authorization", "Bearer " + admin)).andExpect(status().isBadRequest());
    }

    @Test
    void laClaveTemporalObligaACambiarlaAntesDeUsarElSistema() throws Exception {
        String admin = admin();
        String usuario = "temp" + UUID.randomUUID().toString().substring(0, 6);
        String temporal = JsonPath.read(json(post("/api/interno/cuentas"), admin, cuerpoCuenta(usuario, null)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.clave");

        // 1) Entra, pero el API le avisa que debe cambiarla.
        String sesion = login(usuario, temporal).andExpect(status().isOk())
                .andExpect(jsonPath("$.debeCambiarPassword").value(true)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String tokenTemporal = JsonPath.read(sesion, "$.token");

        // 2) Con la clave temporal no puede usar nada mas (esto lo hace el filtro comun de los tres servicios).
        mvc.perform(get("/api/admin/usuarios").header("Authorization", "Bearer " + tokenTemporal))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("CAMBIO_PASSWORD"));

        // 3) La nueva debe ser distinta y la actual debe ser correcta.
        cambiarPassword(tokenTemporal, temporal, temporal).andExpect(status().isBadRequest());
        cambiarPassword(tokenTemporal, "incorrecta", "NuevaClave123*").andExpect(status().isBadRequest());
        String cambiada = cambiarPassword(tokenTemporal, temporal, "NuevaClave123*").andExpect(status().isOk())
                .andExpect(jsonPath("$.debeCambiarPassword").value(false)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        // 4) Con el token nuevo ya no lo frena la clave temporal (sigue sin ser administrador); la temporal dejo de servir.
        mvc.perform(get("/api/admin/usuarios").header("Authorization", "Bearer " + JsonPath.read(cambiada, "$.token")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").doesNotExist());
        login(usuario, temporal).andExpect(status().isUnauthorized());
        login(usuario, "NuevaClave123*").andExpect(status().isOk()).andExpect(jsonPath("$.debeCambiarPassword").value(false));
    }

    // ------------------------------------------------------------ RF-26: suspension por reportes falsos

    ResultActions suspender(String token, int idUsuario) throws Exception {
        var req = post("/api/interno/suspensiones").contentType(MediaType.APPLICATION_JSON)
                .content("{\"idUsuario\":" + idUsuario + ",\"cantidad\":3}");
        if (token != null) {
            req = req.header("X-Servicio-Token", token);
        }
        return mvc.perform(req);
    }

    @Test
    void lasSuspensionesSoloLasPideUnServicioConElSecretoCompartido() throws Exception {
        suspender(null, 4).andExpect(status().isForbidden());
        suspender("secreto-equivocado", 4).andExpect(status().isForbidden());
        // ni un usuario con sesion puede suspender a otro: la ruta no mira el token de la persona
        mvc.perform(post("/api/interno/suspensiones").header("Authorization", "Bearer " + admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"idUsuario\":4,\"cantidad\":3}")).andExpect(status().isForbidden());
        login("ciudadano.demo", "Ciud123*").andExpect(status().isOk());   // nadie fue suspendido
    }

    @Test
    void alSuspenderseUnaCuentaQuedaBloqueadaYSeAvisaALosAdministradoresUnaSolaVez() throws Exception {
        String usuario = "fal" + UUID.randomUUID().toString().substring(0, 6);
        String creada = json(post("/api/interno/cuentas"), admin(), cuerpoCuenta(usuario, "Clave1234*")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        int id = JsonPath.read(creada, "$.cuenta.id");
        org.mockito.Mockito.reset(correo);

        suspender("solo-desarrollo-token-entre-servicios-cambiar-32", id).andExpect(status().isNoContent());

        login(usuario, "Clave1234*").andExpect(status().isLocked());
        verify(correo).enviarAvisoSuspension(eq("admin@alertaquito.ec"), anyString(), eq(usuario), anyString(), eq(3));
        // quedo registrado a nombre del sistema
        mvc.perform(get("/api/interno/auditoria").param("tabla", "USUARIO").param("usuario", "%sistema%")
                        .header("Authorization", "Bearer " + admin()))
                .andExpect(jsonPath("$[?(@.idRegistro=='" + id + "')]").isNotEmpty());

        // un segundo falso no vuelve a avisar y el administrador la puede desbloquear
        org.mockito.Mockito.reset(correo);
        suspender("solo-desarrollo-token-entre-servicios-cambiar-32", id).andExpect(status().isNoContent());
        verify(correo, never()).enviarAvisoSuspension(any(), any(), any(), any(), anyInt());
        mvc.perform(post("/api/admin/usuarios/" + usuario + "/desbloquear").header("Authorization", "Bearer " + admin()))
                .andExpect(status().isNoContent());
        login(usuario, "Clave1234*").andExpect(status().isOk());
    }
}
