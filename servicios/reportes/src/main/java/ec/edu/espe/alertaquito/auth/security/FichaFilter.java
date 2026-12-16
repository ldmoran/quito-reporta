package ec.edu.espe.alertaquito.auth.security;

import ec.edu.espe.alertaquito.service.UsuarioFichaService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Corre despues de la cadena de seguridad: ya con el token validado, completa en el usuario el id de su ficha en la
 * base de negocio (la crea la primera vez). El token solo trae el id de identidad.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class FichaFilter extends OncePerRequestFilter {

    private final UsuarioFichaService fichas;

    public FichaFilter(UsuarioFichaService fichas) {
        this.fichas = fichas;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion != null && autenticacion.getPrincipal() instanceof UsuarioAutenticado u && u.idUsuario() == null) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    u.conIdUsuario(fichas.resolver(u)), null, autenticacion.getAuthorities()));
        }
        chain.doFilter(request, response);
    }
}
