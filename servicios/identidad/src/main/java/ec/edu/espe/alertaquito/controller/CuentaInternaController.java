package ec.edu.espe.alertaquito.controller;

import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.dto.*;
import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;
import ec.edu.espe.alertaquito.service.CorreoService;
import ec.edu.espe.alertaquito.service.UsuarioSeguridadService;
import ec.edu.espe.alertaquito.utils.ClaveTemporal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Collection;
import java.util.Map;

/**
 * API entre servicios: la usa el servicio de reportes cuando el administrador crea o edita un funcionario (el acceso
 * vive aqui; la designacion a una entidad vive en reportes). Reportes reenvia el token del administrador, por eso
 * tambien se exige el perfil ADMINI. El proxy web NO publica /api/interno.
 */
@RestController
@RequestMapping("/api/interno/cuentas")
@PreAuthorize("hasRole('ADMINI')")
public class CuentaInternaController {

    private final UsuarioSeguridadService usuarios;
    private final CorreoService correo;

    public CuentaInternaController(UsuarioSeguridadService usuarios, CorreoService correo) {
        this.usuarios = usuarios;
        this.correo = correo;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CuentaCreadaDTO crear(@Valid @RequestBody CrearCuentaRequest datos, @AuthenticationPrincipal UsuarioAutenticado admin) {
        String clave = datos.password() == null || datos.password().isBlank() ? ClaveTemporal.generar() : datos.password();
        // debeCambiarPassword = true: toda clave puesta por el administrador es temporal.
        UsuarioSeguridad u = usuarios.crear(datos.nombreCompleto(), datos.cedula(), datos.correo(), datos.usuario(),
                clave, datos.perfil(), true, admin.usuario());
        boolean enviado = correo.enviarCredenciales(u.getCorreo(), u.getNombreCompleto(), u.getUsuario(), clave);
        return new CuentaCreadaDTO(desde(u), clave, enviado);
    }

    @GetMapping("/{id}")
    public CuentaDTO obtener(@PathVariable Integer id) {
        return desde(usuarios.obtener(id));
    }

    /** Cedulas por id (la cedula no esta en la base de negocio): ?ids=1,2,3 */
    @GetMapping("/cedulas")
    public Map<Integer, String> cedulas(@RequestParam Collection<Integer> ids) {
        return usuarios.cedulasDe(ids);
    }

    @PutMapping("/{id}")
    public CuentaDTO actualizar(@PathVariable Integer id, @Valid @RequestBody ActualizarCuentaRequest datos,
                                @AuthenticationPrincipal UsuarioAutenticado admin) {
        return desde(usuarios.actualizarDatos(id, datos.nombreCompleto().trim(), datos.cedula(), datos.correo().trim(),
                admin.usuario()));
    }

    @PatchMapping("/{id}/estado")
    public CuentaDTO cambiarEstado(@PathVariable Integer id, @RequestBody CambioEstadoRequest cambio,
                                   @AuthenticationPrincipal UsuarioAutenticado admin) {
        usuarios.cambiarEstado(id, cambio.activo(), admin.usuario());
        return desde(usuarios.obtener(id));
    }

    /** Compensacion: reportes la usa si despues de crear la cuenta fallo la designacion del funcionario. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable Integer id, @AuthenticationPrincipal UsuarioAutenticado admin) {
        usuarios.eliminar(id, admin.usuario());
    }

    private static CuentaDTO desde(UsuarioSeguridad u) {
        return new CuentaDTO(u.getIdUsuario(), u.getUsuario(), u.getNombreCompleto(), u.getCorreo(), u.getCedula());
    }
}
