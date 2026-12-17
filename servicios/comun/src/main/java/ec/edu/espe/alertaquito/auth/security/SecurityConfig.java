package ec.edu.espe.alertaquito.auth.security;

import ec.edu.espe.alertaquito.config.AppProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtAuthenticationFilter jwtFilter,
                                           @Qualifier("alertaQuitoCors") CorsConfigurationSource cors,
                                           @Value("${app.limites.general-por-minuto:60}") int generalPorMinuto,
                                           @Value("${app.limites.cuentas-por-minuto:20}") int cuentasPorMinuto,
                                           @Value("${app.limites.reportes-por-hora:5}") int reportesPorHora,
                                           @Value("${app.limites.login-por-minuto:5}") int loginPorMinuto,
                                           @Value("${app.seguridad.publicos:}") List<String> publicos)
            throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable) // NOSONAR: API sin estado, el token JWT viaja en una cabecera (no en cookies), no hay CSRF que proteger
                .cors(c -> c.configurationSource(cors))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(a -> {
                    a.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                    // Rutas publicas de ESTE servicio (solo identidad las tiene: login, registro, etc.).
                    String[] abiertas = publicos.stream().filter(x -> !x.isBlank()).toArray(String[]::new);
                    if (abiertas.length > 0) {
                        a.requestMatchers(abiertas).permitAll();
                    }
                    a.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    a.anyRequest().authenticated();
                })
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                // Despues del JWT, para poder limitar los reportes por usuario y no solo por IP.
                .addFilterAfter(new LimiteSolicitudesFilter(
                        new LimiteSolicitudesFilter.Limites(generalPorMinuto, cuentasPorMinuto, reportesPorHora, loginPorMinuto)),
                        JwtAuthenticationFilter.class);
        return http.build();
    }

    @Bean("alertaQuitoCors")
    public CorsConfigurationSource corsConfigurationSource(AppProperties props) {
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(props.cors().origenesPermitidos());
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        c.setAllowedHeaders(List.of("*"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", c);
        return source;
    }
}
