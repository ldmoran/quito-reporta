package ec.edu.espe.alertaquito.auth.controller;

import ec.edu.espe.alertaquito.auth.dto.AuthResponseDTO;
import ec.edu.espe.alertaquito.auth.dto.CambiarPasswordRequest;
import ec.edu.espe.alertaquito.auth.dto.LoginRequest;
import ec.edu.espe.alertaquito.auth.dto.OlvidePasswordRequest;
import ec.edu.espe.alertaquito.auth.dto.RestablecerPasswordRequest;
import ec.edu.espe.alertaquito.auth.dto.ReenviarCodigoRequest;
import ec.edu.espe.alertaquito.auth.dto.RegistroCiudadanoRequest;
import ec.edu.espe.alertaquito.auth.dto.VerificarCorreoRequest;
import ec.edu.espe.alertaquito.auth.security.JwtService;
import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.service.RecuperacionPasswordService;
import ec.edu.espe.alertaquito.service.UsuarioSeguridadService;
import ec.edu.espe.alertaquito.service.VerificacionCuentaService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UsuarioSeguridadService usuariosSeguridad;
    private final RecuperacionPasswordService recuperacion;
    private final VerificacionCuentaService verificacion;

    public AuthController(AuthenticationManager authenticationManager, JwtService jwtService,
                          UsuarioSeguridadService usuariosSeguridad, RecuperacionPasswordService recuperacion,
                          VerificacionCuentaService verificacion) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.usuariosSeguridad = usuariosSeguridad;
        this.recuperacion = recuperacion;
        this.verificacion = verificacion;
    }

    @PostMapping("/login")
    public AuthResponseDTO login(@Valid @RequestBody LoginRequest req) {
        Authentication auth = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(req.usuario(), req.password()));
        return respuesta((UsuarioAutenticado) auth.getPrincipal());
    }

    /** Autoregistro: solo crea ciudadanos. Funcionarios y administradores los crea el administrador. */
    @PostMapping("/registro")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> registrar(@Valid @RequestBody RegistroCiudadanoRequest req) {
        var creado = usuariosSeguridad.crear(req.nombreCompleto(), req.cedula(), req.correo(), req.usuario(),
                req.password(), UsuarioAutenticado.CIUDADANO, false, false, req.usuario());
        verificacion.iniciar(creado.getIdUsuario());
        return Map.of("mensaje", "Cuenta creada. Le enviamos un código de 6 dígitos a su correo para activarla.");
    }

    /** Confirma el correo con el código de 6 dígitos. Después de esto ya puede iniciar sesión. */
    @PostMapping("/verificar-correo")
    public Map<String, String> verificarCorreo(@Valid @RequestBody VerificarCorreoRequest req) {
        verificacion.verificar(req.usuario(), req.codigo());
        return Map.of("mensaje", "Correo verificado. Ya puede iniciar sesión.");
    }

    /** "Reenviar código": siempre responde lo mismo, exista o no la cuenta. */
    @PostMapping("/reenviar-codigo")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> reenviarCodigo(@Valid @RequestBody ReenviarCodigoRequest req) {
        verificacion.reenviar(req.usuario());
        return Map.of("mensaje", "Si la cuenta está pendiente de verificar, enviamos un código nuevo a su correo. Vence en "
                + VerificacionCuentaService.MINUTOS_VALIDEZ + " minutos.");
    }

    /** "Olvide mi contrasena": siempre responde lo mismo, exista o no la cuenta (no revela quien esta registrado). */
    @PostMapping("/olvide-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> olvidePassword(@Valid @RequestBody OlvidePasswordRequest req) {
        recuperacion.solicitar(req.identificador());
        return Map.of("mensaje", "Si la cuenta existe, enviamos un correo con las instrucciones. El enlace vence en "
                + RecuperacionPasswordService.MINUTOS_VALIDEZ + " minutos.");
    }

    /** Fija una clave nueva con el enlace recibido por correo. */
    @PostMapping("/restablecer-password")
    public Map<String, String> restablecerPassword(@Valid @RequestBody RestablecerPasswordRequest req) {
        recuperacion.restablecer(req.token(), req.passwordNueva());
        return Map.of("mensaje", "Contraseña actualizada. Ya puede iniciar sesión.");
    }

    /** Permitido incluso con la clave temporal; devuelve un token nuevo ya sin la marca de cambio pendiente. */
    @PostMapping("/cambiar-password")
    public AuthResponseDTO cambiarPassword(@Valid @RequestBody CambiarPasswordRequest req,
                                           @AuthenticationPrincipal UsuarioAutenticado u) {
        usuariosSeguridad.cambiarPassword(u.idUsuarioSeguridad(), req.passwordActual(), req.passwordNueva(), u.usuario());
        return respuesta(u.conPasswordCambiada());
    }

    @GetMapping("/yo")
    public AuthResponseDTO yo(@AuthenticationPrincipal UsuarioAutenticado u) {
        return respuesta(u);
    }

    private AuthResponseDTO respuesta(UsuarioAutenticado u) {
        return new AuthResponseDTO(u.idUsuarioSeguridad(), u.usuario(), u.nombre(), List.copyOf(u.perfiles()),
                jwtService.generar(u), jwtService.expiracionSegundos(), u.debeCambiarPassword());
    }
}
