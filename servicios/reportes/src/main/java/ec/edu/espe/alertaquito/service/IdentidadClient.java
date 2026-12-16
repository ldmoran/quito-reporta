package ec.edu.espe.alertaquito.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import ec.edu.espe.alertaquito.dto.*;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import ec.edu.espe.alertaquito.exception.RecursoNoEncontradoException;
import ec.edu.espe.alertaquito.exception.ServicioNoDisponibleException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Habla con el servicio de IDENTIDAD. Reenvia el token del administrador que hizo la solicitud: identidad vuelve a
 * exigir que sea ADMINI, asi que reportes no puede hacer con las cuentas nada que el administrador no pudiera.
 * Los errores de identidad se traducen a las excepciones de negocio de este servicio.
 */
@Component
public class IdentidadClient {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(IdentidadClient.class);

    private final RestClient http;
    private final String tokenInterno;
    private final ObjectMapper json = new ObjectMapper();

    public IdentidadClient(@Value("${app.identidad.url:http://localhost:8081}") String url,
                           @Value("${app.interno.token:solo-desarrollo-token-entre-servicios-cambiar-32}") String tokenInterno) {
        this.tokenInterno = tokenInterno;
        // El cliente del JDK (no el de HttpURLConnection): este ultimo no sabe enviar PATCH.
        java.net.http.HttpClient cliente = java.net.http.HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(cliente);
        fabrica.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().baseUrl(url).requestFactory(fabrica).build();
    }

    /**
     * RF-26: pide a identidad que suspenda la cuenta de quien acumulo reportes falsos. No lo hace un administrador sino
     * el sistema, asi que no viaja el token de una persona: va un secreto compartido entre servicios. Si identidad no
     * responde se avisa en el log y no se deshace el rechazo del reporte (la suspension puede repetirse con el
     * siguiente falso).
     */
    public void suspenderPorReportesFalsos(Integer idUsuarioSeguridad, int cantidad) {
        try {
            http.post().uri("/api/interno/suspensiones")
                    .header("X-Servicio-Token", tokenInterno)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("idUsuario", idUsuarioSeguridad, "cantidad", cantidad))
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            log.error("No se pudo pedir a identidad la suspension de la cuenta {} por {} reportes falsos",
                    idUsuarioSeguridad, cantidad, e);
        }
    }

    public CuentaCreadaDTO crearCuenta(CrearCuentaRequest datos) {
        return enviar(HttpMethod.POST, "/api/interno/cuentas", datos, CuentaCreadaDTO.class);
    }

    public CuentaDTO obtenerCuenta(Integer id) {
        return enviar(HttpMethod.GET, "/api/interno/cuentas/" + id, null, CuentaDTO.class);
    }

    public CuentaDTO actualizarCuenta(Integer id, ActualizarCuentaRequest datos) {
        return enviar(HttpMethod.PUT, "/api/interno/cuentas/" + id, datos, CuentaDTO.class);
    }

    public CuentaDTO cambiarEstado(Integer id, boolean activo) {
        return enviar(HttpMethod.PATCH, "/api/interno/cuentas/" + id + "/estado", new CambioEstadoRequest(activo), CuentaDTO.class);
    }

    public void eliminarCuenta(Integer id) {
        enviar(HttpMethod.DELETE, "/api/interno/cuentas/" + id, null, Void.class);
    }

    public Map<Integer, String> cedulas(Collection<Integer> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        String lista = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        return enviar(HttpMethod.GET, "/api/interno/cuentas/cedulas?ids={ids}", Map.of("ids", lista), null,
                new ParameterizedTypeReference<Map<Integer, String>>() { });
    }

    public List<AuditoriaDTO> auditoria(String tabla, String accion, String usuarioConComodines, int limite) {
        // Los valores van como variables de la plantilla: el cliente los codifica UNA vez (un % del filtro no se duplica).
        Map<String, Object> variables = new java.util.LinkedHashMap<>();
        StringBuilder q = new StringBuilder("/api/interno/auditoria?limite={limite}");
        variables.put("limite", limite);
        agregar(q, variables, "tabla", tabla);
        agregar(q, variables, "accion", accion);
        agregar(q, variables, "usuario", usuarioConComodines);
        return enviar(HttpMethod.GET, q.toString(), variables, null, new ParameterizedTypeReference<List<AuditoriaDTO>>() { });
    }

    public List<String> tablasAuditadas() {
        return enviar(HttpMethod.GET, "/api/interno/auditoria/tablas", Map.of(), null, new ParameterizedTypeReference<List<String>>() { });
    }

    public List<Map<String, Object>> historial(String tabla, String idRegistro) {
        return enviar(HttpMethod.GET, "/api/interno/auditoria/historial?tabla={tabla}&idRegistro={id}",
                Map.of("tabla", tabla, "id", idRegistro), null, new ParameterizedTypeReference<List<Map<String, Object>>>() { });
    }

    private static void agregar(StringBuilder q, Map<String, Object> variables, String nombre, String valor) {
        if (valor != null) {
            q.append('&').append(nombre).append("={").append(nombre).append('}');
            variables.put(nombre, valor);
        }
    }

    private <T> T enviar(HttpMethod metodo, String ruta, Object cuerpo, Class<T> tipo) {
        return ejecutar(metodo, ruta, Map.of(), cuerpo, r -> tipo == Void.class ? voidNull(r) : r.body(tipo));
    }

    private <T> T enviar(HttpMethod metodo, String ruta, Map<String, ?> variables, Object cuerpo,
                         ParameterizedTypeReference<T> tipo) {
        return ejecutar(metodo, ruta, variables, cuerpo, r -> r.body(tipo));
    }

    @SuppressWarnings("unchecked")
    private static <T> T voidNull(RestClient.ResponseSpec r) {
        r.toBodilessEntity();
        return null;
    }

    private <T> T ejecutar(HttpMethod metodo, String ruta, Map<String, ?> variables, Object cuerpo,
                           java.util.function.Function<RestClient.ResponseSpec, T> lector) {
        try {
            RestClient.RequestBodySpec peticion = http.method(metodo).uri(ruta, variables);
            String token = tokenActual();
            if (token != null) {
                peticion = peticion.header(HttpHeaders.AUTHORIZATION, token);
            }
            if (cuerpo != null) {
                peticion = peticion.contentType(MediaType.APPLICATION_JSON).body(cuerpo);
            }
            return lector.apply(peticion.retrieve());
        } catch (RestClientResponseException e) {
            throw traducir(e);
        } catch (ResourceAccessException e) {
            throw new ServicioNoDisponibleException(
                    "El servicio de identidad no responde en este momento. Intente de nuevo en unos minutos.", e);
        }
    }

    private RuntimeException traducir(RestClientResponseException e) {
        String mensaje = mensajeDe(e);
        int estado = e.getStatusCode().value();
        if (estado == 404) {
            return new RecursoNoEncontradoException(mensaje);
        }
        if (estado == 401 || estado == 403) {
            return new AccessDeniedException(mensaje);
        }
        if (estado >= 500) {
            return new ServicioNoDisponibleException("El servicio de identidad tuvo un problema. Intente de nuevo.", e);
        }
        return new ReglaNegocioException(mensaje);
    }

    private String mensajeDe(RestClientResponseException e) {
        try {
            var nodo = json.readTree(e.getResponseBodyAsString());
            if (nodo.hasNonNull("mensaje")) {
                return nodo.get("mensaje").asText();
            }
        } catch (Exception ignorada) {
            // cuerpo que no es JSON: se usa el texto de abajo
        }
        return "El servicio de identidad rechazo la solicitud.";
    }

    private static String tokenActual() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
            return a.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
        }
        return null;
    }
}
