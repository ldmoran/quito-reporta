package ec.edu.espe.alertaquito.dto;

import ec.edu.espe.alertaquito.entity.seguridad.Perfil;
import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;

import java.util.List;

/** Fila del buscador de usuarios del administrador. No incluye cédula ni clave. */
public record UsuarioAdminDTO(String usuario, String nombreCompleto, String correo, List<String> perfiles,
                              boolean activo, boolean bloqueado, boolean correoVerificado) {

    public static UsuarioAdminDTO desde(UsuarioSeguridad u) {
        return new UsuarioAdminDTO(u.getUsuario(), u.getNombreCompleto(), u.getCorreo(),
                u.getPerfiles().stream().map(Perfil::getCodigo).sorted().toList(),
                u.estaActivo(), Boolean.TRUE.equals(u.getBloqueado()), !Boolean.FALSE.equals(u.getCorreoVerificado()));
    }
}
