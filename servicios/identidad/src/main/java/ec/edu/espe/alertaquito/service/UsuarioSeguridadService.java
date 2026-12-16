package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.auth.service.impl.AuthServiceImpl;
import ec.edu.espe.alertaquito.entity.seguridad.Perfil;
import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;
import ec.edu.espe.alertaquito.exception.RecursoNoEncontradoException;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import ec.edu.espe.alertaquito.repository.seguridad.PerfilRepository;
import ec.edu.espe.alertaquito.repository.seguridad.UsuarioSeguridadRepository;
import ec.edu.espe.alertaquito.utils.PoliticaPassword;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Altas, bajas y desbloqueos en la base de SEGURIDAD. */
@Service
public class UsuarioSeguridadService {

    private static final String TM = "seguridadTransactionManager";

    private final UsuarioSeguridadRepository usuarios;
    private final PerfilRepository perfiles;
    private final PasswordEncoder encoder;
    private final AuditoriaSesionSeguridad auditoria;

    public UsuarioSeguridadService(UsuarioSeguridadRepository usuarios, PerfilRepository perfiles,
                                   PasswordEncoder encoder, AuditoriaSesionSeguridad auditoria) {
        this.usuarios = usuarios;
        this.perfiles = perfiles;
        this.encoder = encoder;
        this.auditoria = auditoria;
    }

    /** Cuentas que crea el administrador: nacen con el correo verificado (reciben su clave temporal ahi). */
    @Transactional(transactionManager = TM)
    public UsuarioSeguridad crear(String nombreCompleto, String cedula, String correo, String login,
                                  String password, String codigoPerfil, boolean debeCambiarPassword, String actor) {
        return crear(nombreCompleto, cedula, correo, login, password, codigoPerfil, debeCambiarPassword, true, actor);
    }

    /** @param correoVerificado false en el autoregistro: la persona debe ingresar el codigo enviado a su correo. */
    @Transactional(transactionManager = TM)
    public UsuarioSeguridad crear(String nombreCompleto, String cedula, String correo, String login,
                                  String password, String codigoPerfil, boolean debeCambiarPassword,
                                  boolean correoVerificado, String actor) {
        if (usuarios.existsByUsuario(login)) {
            throw new ReglaNegocioException("El nombre de usuario '" + login + "' ya esta en uso.");
        }
        if (usuarios.existsByCorreo(correo)) {
            throw new ReglaNegocioException("El correo '" + correo + "' ya esta registrado.");
        }
        PoliticaPassword.exigir(password, login);
        Perfil perfil = perfiles.findByAplicacionCodigoAndCodigo(AuthServiceImpl.APLICACION, codigoPerfil)
                .orElseThrow(() -> new RecursoNoEncontradoException("Perfil inexistente: " + codigoPerfil));

        auditoria.marcarSeguridad(actor);
        UsuarioSeguridad u = new UsuarioSeguridad();
        u.setUsuario(login);
        u.setNombreCompleto(nombreCompleto);
        u.setCedula(cedula);
        u.setCorreo(correo);
        u.setPasswordHash(encoder.encode(password));
        u.setEstado("A");
        u.setIntentosFallidos((short) 0);
        u.setBloqueado(false);
        u.setDebeCambiarPassword(debeCambiarPassword);
        u.setCorreoVerificado(correoVerificado);
        u.getPerfiles().add(perfil);
        return usuarios.save(u);
    }

    @Transactional(transactionManager = TM)
    public void cambiarEstado(Integer idUsuarioSeguridad, boolean activo, String actor) {
        UsuarioSeguridad u = buscar(idUsuarioSeguridad);
        auditoria.marcarSeguridad(actor);
        u.setEstado(activo ? "A" : "I");
        usuarios.save(u);
    }

    @Transactional(transactionManager = TM)
    public void desbloquear(String login, String actor) {
        UsuarioSeguridad u = usuarios.findByUsuario(login)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario inexistente: " + login));
        auditoria.marcarSeguridad(actor);
        u.setBloqueado(false);      // el trigger reinicia intentos_fallidos
        usuarios.save(u);
    }

    /**
     * RF-26: bloquea la cuenta (queda a la espera de que un administrador la revise y la desbloquee).
     * @return true si la bloqueo ahora; false si ya estaba bloqueada o inactiva (no se avisa dos veces)
     */
    @Transactional(transactionManager = TM)
    public boolean suspenderPorReportesFalsos(Integer idUsuarioSeguridad) {
        UsuarioSeguridad u = buscar(idUsuarioSeguridad);
        if (Boolean.TRUE.equals(u.getBloqueado()) || !u.estaActivo()) {
            return false;
        }
        auditoria.marcarSeguridad("sistema");
        u.setBloqueado(true);
        usuarios.save(u);
        return true;
    }

    @Transactional(transactionManager = TM, readOnly = true)
    public java.util.List<UsuarioSeguridad> administradores() {
        return usuarios.administradoresActivos();
    }

    /** El propio usuario cambia su clave (la temporal o la que ya tenia). */
    @Transactional(transactionManager = TM)
    public void cambiarPassword(Integer idUsuarioSeguridad, String actual, String nueva, String actor) {
        UsuarioSeguridad u = buscar(idUsuarioSeguridad);
        if (!encoder.matches(actual, u.getPasswordHash())) {
            throw new ReglaNegocioException("La contraseña actual no es correcta.");
        }
        PoliticaPassword.exigir(nueva, u.getUsuario());
        if (actual.equals(nueva)) {
            throw new ReglaNegocioException("La contraseña nueva debe ser distinta de la actual.");
        }
        auditoria.marcarSeguridad(actor);
        u.setPasswordHash(encoder.encode(nueva));
        u.setDebeCambiarPassword(false);
        usuarios.save(u);
    }

    /** El administrador asigna una clave temporal nueva (olvido de clave) y la persona debera cambiarla. */
    @Transactional(transactionManager = TM)
    public UsuarioSeguridad restablecerPassword(String login, String claveTemporal, String actor) {
        UsuarioSeguridad u = usuarios.findByUsuario(login)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario inexistente: " + login));
        auditoria.marcarSeguridad(actor);
        u.setPasswordHash(encoder.encode(claveTemporal));
        u.setDebeCambiarPassword(true);
        return usuarios.save(u);
    }

    /** Datos personales de la cuenta (nombre, cedula, correo). El login no se cambia. */
    @Transactional(transactionManager = TM)
    public UsuarioSeguridad actualizarDatos(Integer idUsuarioSeguridad, String nombreCompleto, String cedula,
                                            String correo, String actor) {
        UsuarioSeguridad u = buscar(idUsuarioSeguridad);
        if (usuarios.existsByCorreoIgnoreCaseAndIdUsuarioNot(correo, idUsuarioSeguridad)) {
            throw new ReglaNegocioException("El correo '" + correo + "' ya esta registrado por otro usuario.");
        }
        auditoria.marcarSeguridad(actor);
        u.setNombreCompleto(nombreCompleto);
        u.setCedula(cedula);
        u.setCorreo(correo);
        return usuarios.save(u);
    }

    /** Cedulas por id de seguridad, para armar el listado de funcionarios (la cedula no esta en la base de negocio). */
    @Transactional(transactionManager = TM, readOnly = true)
    public java.util.Map<Integer, String> cedulasDe(java.util.Collection<Integer> ids) {
        java.util.Map<Integer, String> mapa = new java.util.HashMap<>();
        usuarios.findAllById(ids).forEach(u -> mapa.put(u.getIdUsuario(), u.getCedula()));
        return mapa;
    }

    /** Buscador de usuarios del administrador: hasta 50 coincidencias. Sin texto devuelve los primeros 50. */
    @Transactional(transactionManager = TM, readOnly = true)
    public java.util.List<UsuarioSeguridad> buscar(String texto) {
        String q = texto == null ? "" : texto.trim();
        return usuarios.buscar(q, org.springframework.data.domain.PageRequest.of(0, 50));
    }

    @Transactional(transactionManager = TM, readOnly = true)
    public UsuarioSeguridad obtener(Integer idUsuarioSeguridad) {
        return buscar(idUsuarioSeguridad);
    }

    /** Compensacion si la parte de negocio falla despues de crear el usuario (son 2 bases, sin transaccion comun). */
    @Transactional(transactionManager = TM)
    public void eliminar(Integer idUsuarioSeguridad, String actor) {
        UsuarioSeguridad u = buscar(idUsuarioSeguridad);
        auditoria.marcarSeguridad(actor);
        u.getPerfiles().clear();
        usuarios.saveAndFlush(u);
        usuarios.delete(u);
    }

    private UsuarioSeguridad buscar(Integer id) {
        return usuarios.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario inexistente: " + id));
    }
}
