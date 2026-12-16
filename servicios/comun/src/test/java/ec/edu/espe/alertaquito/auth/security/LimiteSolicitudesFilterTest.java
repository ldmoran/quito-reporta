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
        return new LimiteSolicitudesFilter(new LimiteSolicitudesFilter.Limites(general, cuentas, reportes), reloj::get);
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
    void los_intentos_de_login_y_registro_tienen_un_limite_mas_estricto() throws Exception {
        var f = filtro(1000, 2, 100);

        assertEquals(200, llamar(f, "POST", "/api/auth/login", "1.1.1.1").getStatus());
        assertEquals(200, llamar(f, "POST", "/api/auth/registro", "1.1.1.1").getStatus());
        assertEquals(429, llamar(f, "POST", "/api/auth/login", "1.1.1.1").getStatus());
        // lo que no es de cuentas sigue funcionando
        assertEquals(200, llamar(f, "GET", "/api/reportes/mios", "1.1.1.1").getStatus());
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
