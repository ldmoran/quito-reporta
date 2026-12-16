package ec.edu.espe.alertaquito.controller;

import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;
import ec.edu.espe.alertaquito.service.CorreoService;
import ec.edu.espe.alertaquito.service.UsuarioSeguridadService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * RF-26: el servicio de reportes pide suspender a quien acumula 3 reportes falsos. No lo pide una persona sino el
 * sistema, asi que no hay token de usuario: la ruta es publica para el filtro JWT y se protege con un secreto
 * compartido entre servicios (cabecera X-Servicio-Token, TOKEN_INTERNO). El proxy web no publica /api/interno.
 */
@RestController
@RequestMapping("/api/interno/suspensiones")
public class SuspensionInternaController {

    private static final Logger log = LoggerFactory.getLogger(SuspensionInternaController.class);

    public record SuspensionRequest(@NotNull Integer idUsuario, @Positive int cantidad) {
    }

    private final UsuarioSeguridadService usuarios;
    private final CorreoService correo;
    private final byte[] token;

    public SuspensionInternaController(UsuarioSeguridadService usuarios, CorreoService correo,
                                       @Value("${app.interno.token:solo-desarrollo-token-entre-servicios-cambiar-32}") String token) {
        this.usuarios = usuarios;
        this.correo = correo;
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void suspender(@RequestHeader(value = "X-Servicio-Token", required = false) String recibido,
                          @Valid @RequestBody SuspensionRequest datos) {
        // Comparacion en tiempo constante: no se filtra el secreto por cuanto tarda en rechazar.
        if (recibido == null || !MessageDigest.isEqual(token, recibido.getBytes(StandardCharsets.UTF_8))) {
            throw new AccessDeniedException("Servicio no autorizado.");
        }
        if (!usuarios.suspenderPorReportesFalsos(datos.idUsuario())) {
            return;   // ya estaba bloqueada: no se vuelve a avisar
        }
        UsuarioSeguridad u = usuarios.obtener(datos.idUsuario());
        log.warn("Cuenta {} suspendida por {} reportes falsos", u.getUsuario(), datos.cantidad());
        for (UsuarioSeguridad admin : usuarios.administradores()) {
            correo.enviarAvisoSuspension(admin.getCorreo(), admin.getNombreCompleto(), u.getUsuario(),
                    u.getNombreCompleto(), datos.cantidad());
        }
    }
}
