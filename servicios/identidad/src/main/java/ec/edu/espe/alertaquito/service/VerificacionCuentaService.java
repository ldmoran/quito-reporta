package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;
import ec.edu.espe.alertaquito.entity.seguridad.VerificacionCorreo;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import ec.edu.espe.alertaquito.repository.seguridad.UsuarioSeguridadRepository;
import ec.edu.espe.alertaquito.repository.seguridad.VerificacionCorreoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;

/**
 * Verificación de la cuenta del ciudadano por correo.
 *
 * <ul>
 *   <li>Código aleatorio de 6 dígitos ({@link SecureRandom}); en la base solo se guarda su HMAC-SHA-256 con un
 *       secreto del servidor, así quien lea la tabla no puede deducir el código.</li>
 *   <li>Vence a los {@value #MINUTOS_VALIDEZ} minutos y admite {@value #MAX_INTENTOS} intentos por código;
 *       la comparación es de tiempo constante.</li>
 *   <li>Máximo {@value #MAX_ENVIOS_POR_HORA} envíos por cuenta por hora (no sirve para llenar buzones ajenos).</li>
 *   <li>Las respuestas no revelan si una cuenta existe.</li>
 *   <li>Si el correo está apagado (desarrollo sin SMTP) no hay cómo entregar el código: la cuenta se da por
 *       verificada y queda un aviso en el registro de la aplicación.</li>
 * </ul>
 */
@Service
public class VerificacionCuentaService {

    public static final int MINUTOS_VALIDEZ = 10;
    public static final int MAX_INTENTOS = 5;
    public static final int MAX_ENVIOS_POR_HORA = 3;
    private static final String MENSAJE_INVALIDO = "El código no es válido o ya venció. Pida uno nuevo.";
    private static final Logger log = LoggerFactory.getLogger(VerificacionCuentaService.class);
    private static final String TM = "seguridadTransactionManager";
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private final UsuarioSeguridadRepository usuarios;
    private final VerificacionCorreoRepository codigos;
    private final AuditoriaSesionSeguridad auditoria;
    private final CorreoService correo;
    private final byte[] pepper;

    public VerificacionCuentaService(UsuarioSeguridadRepository usuarios, VerificacionCorreoRepository codigos,
                                     AuditoriaSesionSeguridad auditoria, CorreoService correo,
                                     @Value("${app.verificacion.pepper}") String pepper) {
        this.usuarios = usuarios;
        this.codigos = codigos;
        this.auditoria = auditoria;
        this.correo = correo;
        this.pepper = pepper.getBytes(StandardCharsets.UTF_8);
    }

    /** Primer envío, justo después del registro. Marca la cuenta como pendiente (o verificada si no hay correo). */
    @Transactional(transactionManager = TM)
    public void iniciar(Integer idUsuarioSeguridad) {
        UsuarioSeguridad u = usuarios.findById(idUsuarioSeguridad).orElseThrow();
        if (!correo.habilitado()) {
            log.warn("Correo deshabilitado: la cuenta {} se da por verificada porque no hay como enviar el codigo.",
                    u.getUsuario());
            auditoria.marcarSeguridad(u.getUsuario());
            u.setCorreoVerificado(true);
            usuarios.save(u);
            return;
        }
        enviarNuevoCodigo(u);
    }

    /** "Reenviar código": respuesta siempre igual exista o no la cuenta. */
    @Transactional(transactionManager = TM)
    public void reenviar(String login) {
        UsuarioSeguridad u = usuarios.findByUsuario(login == null ? "" : login.trim()).orElse(null);
        if (u == null || !u.estaActivo() || Boolean.TRUE.equals(u.getCorreoVerificado())) {
            return;
        }
        long recientes = codigos.countByUsuarioIdUsuarioAndFechaCreacionAfter(u.getIdUsuario(),
                LocalDateTime.now().minusHours(1));
        if (recientes >= MAX_ENVIOS_POR_HORA) {
            log.warn("Demasiados envios de codigo de verificacion para el usuario {}", u.getUsuario());
            return;
        }
        enviarNuevoCodigo(u);
    }

    /**
     * noRollbackFor: cuando el código es incorrecto se lanza una excepción, pero el contador de intentos SÍ debe
     * quedar guardado (si no, se podría probar sin límite).
     */
    @Transactional(transactionManager = TM, noRollbackFor = ReglaNegocioException.class)
    public void verificar(String login, String codigo) {
        UsuarioSeguridad u = usuarios.findByUsuario(login == null ? "" : login.trim()).orElse(null);
        if (u == null || codigo == null || !codigo.matches("\\d{6}")) {
            throw new ReglaNegocioException(MENSAJE_INVALIDO);
        }
        if (Boolean.TRUE.equals(u.getCorreoVerificado())) {
            return;                                     // ya estaba verificada: nada que hacer
        }
        VerificacionCorreo v = codigos
                .findFirstByUsuarioIdUsuarioAndUsadoFalseAndFechaExpiracionAfterOrderByFechaCreacionDesc(
                        u.getIdUsuario(), LocalDateTime.now())
                .orElseThrow(() -> new ReglaNegocioException(MENSAJE_INVALIDO));

        if (!iguales(hash(codigo), v.getCodigoHash())) {
            int n = v.getIntentos() + 1;
            v.setIntentos((short) n);
            if (n >= MAX_INTENTOS) {
                v.setUsado(true);
                codigos.save(v);
                throw new ReglaNegocioException("Superó los " + MAX_INTENTOS + " intentos. Pida un código nuevo.");
            }
            codigos.save(v);
            throw new ReglaNegocioException("El código no es correcto. Le quedan " + (MAX_INTENTOS - n) + " intentos.");
        }
        auditoria.marcarSeguridad(u.getUsuario());
        u.setCorreoVerificado(true);
        usuarios.save(u);
        codigos.anularPendientes(u.getIdUsuario());
    }

    private void enviarNuevoCodigo(UsuarioSeguridad u) {
        String codigo = generarCodigo();
        codigos.anularPendientes(u.getIdUsuario());
        VerificacionCorreo v = new VerificacionCorreo();
        v.setUsuario(u);
        v.setCodigoHash(hash(codigo));
        v.setIntentos((short) 0);
        v.setFechaCreacion(LocalDateTime.now());
        v.setFechaExpiracion(LocalDateTime.now().plusMinutes(MINUTOS_VALIDEZ));
        v.setUsado(false);
        codigos.save(v);
        correo.enviarCodigoVerificacion(u.getCorreo(), u.getNombreCompleto(), codigo, MINUTOS_VALIDEZ);
    }

    static String generarCodigo() {
        return String.format("%06d", ALEATORIO.nextInt(1_000_000));
    }

    String hash(String codigo) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(pepper, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(codigo.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Comparación de tiempo constante. */
    private static boolean iguales(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), String.valueOf(b).getBytes(StandardCharsets.UTF_8));
    }
}
