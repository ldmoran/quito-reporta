package ec.edu.espe.alertaquito.auth.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Límite de solicitudes por usuario o dirección IP (mitiga denegación de servicio y abuso, y desalienta los
 * reportes falsos o repetidos).
 *
 * <ul>
 *   <li><b>General:</b> máximo de solicitudes por minuto por dirección IP, a toda la API.</li>
 *   <li><b>Cuentas:</b> máximo de intentos por minuto por IP a login, registro, recuperación y verificación.</li>
 *   <li><b>Reportes:</b> máximo de reportes nuevos por hora por usuario (o por IP si no hay sesión).</li>
 * </ul>
 *
 * Al superar un límite responde 429 con {@code Retry-After}. Es una ventana deslizante en memoria: suficiente
 * para una sola instancia; con varias instancias habría que mover el contador a una base compartida.
 * Se crea con {@code new} en la cadena de seguridad (no es un bean) para que se ejecute una sola vez.
 */
public class LimiteSolicitudesFilter extends OncePerRequestFilter {

    public record Limites(int generalPorMinuto, int cuentasPorMinuto, int reportesPorHora, int loginPorMinuto) {
    }

    private static final Duration MINUTO = Duration.ofMinutes(1);
    private static final Duration HORA = Duration.ofHours(1);
    private static final int PURGAR_CADA = 500;

    private final Limites limites;
    private final LongSupplier reloj;
    private final ConcurrentHashMap<String, Deque<Long>> registros = new ConcurrentHashMap<>();
    private int llamadas;

    public LimiteSolicitudesFilter(Limites limites) {
        this(limites, System::currentTimeMillis);
    }

    LimiteSolicitudesFilter(Limites limites, LongSupplier reloj) {
        this.limites = limites;
        this.reloj = reloj;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String ip = req.getRemoteAddr();
        // Por usuario si ya inicio sesion (el filtro corre despues del JWT) y por IP si no: asi detras de un proxy
        // que comparte la IP un usuario no gasta el cupo de los demas.
        long espera = permitir("gen:" + identidad(ip), limites.generalPorMinuto(), MINUTO);
        if (espera == 0 && esLogin(req)) {
            espera = permitir("login:" + ip, limites.loginPorMinuto(), MINUTO);
        }
        if (espera == 0 && esCuentas(req)) {
            espera = permitir("cuentas:" + ip, limites.cuentasPorMinuto(), MINUTO);
        }
        if (espera == 0 && esCreacionDeReporte(req)) {
            espera = permitir("reportes:" + identidad(ip), limites.reportesPorHora(), HORA);
        }
        if (espera > 0) {
            rechazar(res, espera);
            return;
        }
        chain.doFilter(req, res);
    }

    private static boolean esLogin(HttpServletRequest req) {
        return "POST".equals(req.getMethod()) && req.getRequestURI().equals("/api/auth/login");
    }

    private static boolean esCuentas(HttpServletRequest req) {
        return "POST".equals(req.getMethod()) && req.getRequestURI().startsWith("/api/auth/")
                && !req.getRequestURI().equals("/api/auth/cambiar-password") && !esLogin(req);
    }

    private static boolean esCreacionDeReporte(HttpServletRequest req) {
        return "POST".equals(req.getMethod()) && req.getRequestURI().equals("/api/reportes");
    }

    private static String identidad(String ip) {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.isAuthenticated() && a.getPrincipal() instanceof UsuarioAutenticado u) {
            return "u" + u.idUsuarioSeguridad();
        }
        return "ip" + ip;
    }

    /** @return 0 si la solicitud se permite; si no, los segundos que faltan para que se libere un cupo. */
    long permitir(String clave, int maximo, Duration ventana) {
        long ahora = reloj.getAsLong();
        long desde = ahora - ventana.toMillis();
        Deque<Long> marcas = registros.computeIfAbsent(clave, k -> new ArrayDeque<>());
        long espera = 0;
        synchronized (marcas) {
            while (!marcas.isEmpty() && marcas.peekFirst() <= desde) {
                marcas.pollFirst();
            }
            if (marcas.size() >= maximo) {
                espera = Math.max(1, (marcas.peekFirst() + ventana.toMillis() - ahora + 999) / 1000);
            } else {
                marcas.addLast(ahora);
            }
        }
        purgarDeVezEnCuando(ahora);
        return espera;
    }

    private synchronized void purgarDeVezEnCuando(long ahora) {
        if (++llamadas % PURGAR_CADA != 0) {
            return;
        }
        long desde = ahora - HORA.toMillis();
        registros.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                return e.getValue().isEmpty() || e.getValue().peekLast() <= desde;
            }
        });
    }

    private static void rechazar(HttpServletResponse res, long segundos) throws IOException {
        res.setStatus(429);
        res.setHeader("Retry-After", String.valueOf(segundos));
        res.setContentType("application/json");
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.getWriter().write("{\"mensaje\":\"Demasiadas solicitudes. Espere " + segundos
                + " segundos e intente de nuevo.\"}");
    }
}
