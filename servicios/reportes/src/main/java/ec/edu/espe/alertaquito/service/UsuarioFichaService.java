package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.entity.negocio.Usuario;
import ec.edu.espe.alertaquito.repository.negocio.UsuarioRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Mantiene en la base de negocio la ficha de cada persona que usa este servicio. Antes la creaba el login; ahora el
 * login es de identidad y la ficha se crea la primera vez que la persona llega aqui, con los datos que viajan en el
 * token (usuario, nombre, correo). Asi reportes no necesita preguntarle nada a identidad en cada solicitud.
 */
@Service
public class UsuarioFichaService {

    /** No se reescribe el ultimo acceso en cada solicitud: basta con refrescarlo cada pocos minutos. */
    private static final Duration REFRESCO = Duration.ofMinutes(5);

    private final UsuarioRepository usuarios;

    public UsuarioFichaService(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    /** Crea la ficha si no existe, o la refresca si cambio el nombre o el correo. Devuelve su id. */
    @Transactional(transactionManager = "negocioTransactionManager")
    public Integer resolver(UsuarioAutenticado u) {
        LocalDateTime ahora = LocalDateTime.now();
        Usuario ficha = usuarios.findByIdUsuarioSeguridad(u.idUsuarioSeguridad()).orElse(null);
        if (ficha == null) {
            ficha = new Usuario();
            ficha.setIdUsuarioSeguridad(u.idUsuarioSeguridad());
        } else if (igual(ficha, u) && ficha.getUltimoAcceso() != null
                && Duration.between(ficha.getUltimoAcceso().atZone(ZoneId.systemDefault()), ahora.atZone(ZoneId.systemDefault())).compareTo(REFRESCO) < 0) {
            return ficha.getIdUsuario();
        }
        ficha.setUsuario(u.usuario());
        ficha.setNombreCompleto(u.nombre());
        ficha.setCorreo(u.correo());
        ficha.setUltimoAcceso(ahora);
        return usuarios.save(ficha).getIdUsuario();
    }

    private static boolean igual(Usuario f, UsuarioAutenticado u) {
        return u.usuario().equals(f.getUsuario()) && u.nombre().equals(f.getNombreCompleto())
                && java.util.Objects.equals(u.correo(), f.getCorreo());
    }
}
