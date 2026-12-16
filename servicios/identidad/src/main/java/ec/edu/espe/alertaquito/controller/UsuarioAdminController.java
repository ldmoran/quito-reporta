package ec.edu.espe.alertaquito.controller;

import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.dto.CredencialesTemporalesDTO;
import ec.edu.espe.alertaquito.dto.UsuarioAdminDTO;
import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;
import ec.edu.espe.alertaquito.service.CorreoService;
import ec.edu.espe.alertaquito.service.UsuarioSeguridadService;
import ec.edu.espe.alertaquito.utils.ClaveTemporal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Lo que el administrador hace con las cuentas de cualquier persona: buscar, desbloquear, restablecer la clave. */
@RestController
@RequestMapping("/api/admin/usuarios")
@PreAuthorize("hasRole('ADMINI')")
public class UsuarioAdminController {

    private final UsuarioSeguridadService usuarios;
    private final CorreoService correo;

    public UsuarioAdminController(UsuarioSeguridadService usuarios, CorreoService correo) {
        this.usuarios = usuarios;
        this.correo = correo;
    }

    /** Buscador de usuarios (por usuario, nombre o correo) para desbloquear o restablecer la clave sin teclear el login. */
    @GetMapping
    public List<UsuarioAdminDTO> buscar(@RequestParam(defaultValue = "") String q) {
        return usuarios.buscar(q).stream().map(UsuarioAdminDTO::desde).toList();
    }

    @PostMapping("/{usuario}/desbloquear")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desbloquear(@PathVariable String usuario, @AuthenticationPrincipal UsuarioAutenticado admin) {
        usuarios.desbloquear(usuario, admin.usuario());
    }

    @PostMapping("/{usuario}/restablecer-password")
    public CredencialesTemporalesDTO restablecerPassword(@PathVariable String usuario,
                                                         @AuthenticationPrincipal UsuarioAutenticado admin) {
        String clave = ClaveTemporal.generar();
        UsuarioSeguridad u = usuarios.restablecerPassword(usuario, clave, admin.usuario());
        boolean enviado = correo.enviarCredenciales(u.getCorreo(), u.getNombreCompleto(), u.getUsuario(), clave);
        return new CredencialesTemporalesDTO(u.getUsuario(), clave, enviado);
    }
}
