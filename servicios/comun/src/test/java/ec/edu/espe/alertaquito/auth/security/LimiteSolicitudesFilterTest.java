package ec.edu.espe.alertaquito.auth.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LimiteSolicitudesFilterTest {

    private final AtomicLong reloj = new AtomicLong(1_000_000);

    private LimiteSolicitudesFilter filtro(int general, int cuentas, int reportes) {
        return filtro(general, cuentas, reportes, 100);
    }

    private LimiteSolicitudesFilter filtro(int general, int cuentas, int reportes, int login) {
        return new LimiteSolicitudesFilter(new LimiteSolicitudesFilter.Limites(general, cuentas, reportes, login), reloj::get);
    }

    private MockHttpServletResponse llamar(LimiteSolicitudesFilter f, String metodo, String uri, String ip) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(metodo, uri);
        req.setRemoteAddr(ip);
        MockHttpServletResponse res = new MockHttpServletResponse();
        f.doFilter(req, res, mock(FilterChain.class));
        return res;
    }

    @Test
    void permite_hasta_el_maximo_y_luego_responde_429_con_retry_after() throws Exception {
        var f = filtro(3, 100, 100);

        for (int i = 0; i < 3; i++) {
            assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
        }
        var bloqueada = llamar(f, "GET", "/api/reportes/mios", "1.1.1.1");

        assertEquals(429, bloqueada.getStatus());
        assertNotNull(bloqueada.getHeader("Retry-After"));
        assertTrue(bloqueada.getContentAsString().contains("Demasiadas solicitudes"));
    }

    @Test
    void cada_direccion_ip_tiene_su_propio_cupo() throws Exception {
        var f = filtro(1, 100, 100);

        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
        assertEquals(429, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "2.2.2.2").getStatus());
    }

    @Test
    void el_cupo_se_libera_cuando_pasa_la_ventana() throws Exception {
        var f = filtro(1, 100, 100);

        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
        assertEquals(429, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
        reloj.addAndGet(Duration.ofSeconds(61).toMillis());

        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
    }

    @Test
    void el_login_tiene_su_propio_limite_por_minuto() throws Exception {
        var f = filtro(1000, 100, 100, 2);

        assertEquals(200, llamar(f, "POST", "/api/auth/login", "1.1.1.1").getStatus());
        assertEquals(200, llamar(f, "POST", "/api/auth/login", "1.1.1.1").getStatus());
        assertEquals(429, llamar(f, "POST", "/api/auth/login", "1.1.1.1").getStatus());
        // el registro no gasta el cupo del login, y lo que no es de cuentas sigue funcionando
        assertEquals(200, llamar(f, "POST", "/api/auth/registro", "1.1.1.1").getStatus());
        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
        // otra direccion tiene su propio cupo de login
        assertEquals(200, llamar(f, "POST", "/api/auth/login", "2.2.2.2").getStatus());
    }

    @Test
    void el_registro_y_la_recuperacion_tienen_un_limite_mas_estricto() throws Exception {
        var f = filtro(1000, 2, 100, 100);

        assertEquals(200, llamar(f, "POST", "/api/auth/registro", "1.1.1.1").getStatus());
        assertEquals(200, llamar(f, "POST", "/api/auth/olvide-password", "1.1.1.1").getStatus());
        assertEquals(429, llamar(f, "POST", "/api/auth/registro", "1.1.1.1").getStatus());
        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
    }

    @Test
    void con_sesion_el_limite_general_es_por_usuario_y_no_por_direccion() throws Exception {
        var f = filtro(2, 100, 100, 100);
        try {
            for (int i = 0; i < 2; i++) {
                autenticar(1);
                assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "9.9.9.9").getStatus());
            }
            autenticar(1);
            assertEquals(429, llamar(f, "GET", "/api/reportes/mios", "9.9.9.9").getStatus());
            // otra persona detras de la misma direccion (un proxy) conserva su cupo
            autenticar(2);
            assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "9.9.9.9").getStatus());
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    private static void autenticar(int idSeguridad) {
        var u = new UsuarioAutenticado(null, idSeguridad, "u" + idSeguridad, "U", "u@x.ec", java.util.Set.of("CIUDAD"), false);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(u, null, java.util.List.of()));
    }

    @Test
    void limita_los_reportes_nuevos_por_hora() throws Exception {
        var f = filtro(1000, 1000, 2);

        assertEquals(200, llamar(f, "POST", "/api/reportes", "1.1.1.1").getStatus());
        assertEquals(200, llamar(f, "POST", "/api/reportes", "1.1.1.1").getStatus());
        assertEquals(429, llamar(f, "POST", "/api/reportes", "1.1.1.1").getStatus());
        // consultar no cuenta como crear
        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
    }

    @Test
    void no_toca_lo_que_no_es_de_la_api() throws Exception {
        var f = filtro(1, 1, 1);

        for (int i = 0; i < 5; i++) {
            assertEquals(200, llamar(f, "GET", "/actuator/health", "1.1.1.1").getStatus());
        }
    }
}
