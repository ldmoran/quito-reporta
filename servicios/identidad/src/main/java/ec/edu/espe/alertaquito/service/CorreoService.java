package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.config.AppProperties;
import ec.edu.espe.alertaquito.utils.PlantillaCorreo;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Envio de credenciales por correo. Apagado por defecto (app.correo.habilitado=false):
 * en desarrollo se usa Mailpit (docker-compose) y en produccion un SMTP real.
 * Cada correo sale con version HTML (plantilla de marca) y version en texto plano de respaldo.
 * Un fallo al enviar NUNCA tumba la operacion: se registra y devuelve false para
 * que el administrador entregue la clave por otro medio.
 */
@Service
public class CorreoService {

    private static final Logger log = LoggerFactory.getLogger(CorreoService.class);

    private static final ClassPathResource LOGO = new ClassPathResource("correo/logo.png");

    private final ObjectProvider<JavaMailSender> sender;
    private final AppProperties.Correo config;

    public CorreoService(ObjectProvider<JavaMailSender> sender, AppProperties props) {
        this.sender = sender;
        this.config = props.correo();
    }

    public boolean habilitado() {
        return config.habilitado() && sender.getIfAvailable() != null;
    }

    /** Enlace para elegir una clave nueva ("olvide mi contrasena"). */
    public boolean enviarRestablecimiento(String destino, String nombre, String usuario, String enlace, int minutos) {
        if (!habilitado()) {
            log.warn("Correo deshabilitado: no se envio el enlace de restablecimiento a {}", destino);
            return false;
        }
        String texto = """
                Hola %s,

                Recibimos una solicitud para restablecer la contraseña del usuario %s.
                Para elegir una nueva abra este enlace (vence en %d minutos y sirve una sola vez):

                %s

                Si usted no lo solicitó, ignore este mensaje: su contraseña actual no cambia.
                """.formatted(nombre, usuario, minutos, enlace);
        return enviar(destino, "Alerta Quito: restablecer su contraseña", texto,
                PlantillaCorreo.restablecimiento(nombre, usuario, enlace, minutos), "el enlace de restablecimiento");
    }

    /** Código de 6 dígitos para verificar la cuenta del ciudadano al registrarse. */
    public boolean enviarCodigoVerificacion(String destino, String nombre, String codigo, int minutos) {
        if (!habilitado()) {
            log.warn("Correo deshabilitado: no se envio el codigo de verificacion a {}", destino);
            return false;
        }
        String texto = """
                Hola %s,

                Para activar su cuenta de Alerta Quito, escriba este código de 6 dígitos en la pantalla de verificación:

                %s

                El código vence en %d minutos y admite 5 intentos. No lo comparta con nadie.
                Si usted no creó esta cuenta, ignore este mensaje.
                """.formatted(nombre, codigo, minutos);
        return enviar(destino, "Alerta Quito: su código de verificación", texto,
                PlantillaCorreo.verificacion(nombre, codigo, minutos), "el codigo de verificacion");
    }

    /** @return true si el correo salio hacia el servidor SMTP */
    public boolean enviarCredenciales(String destino, String nombre, String usuario, String claveTemporal) {
        if (!habilitado()) {
            return false;
        }
        String texto = """
                Hola %s,

                El administrador de Alerta Quito creó o restableció su acceso.

                Sistema:        %s
                Usuario:        %s
                Clave temporal: %s

                Por seguridad, el sistema le pedirá cambiar esta clave en su primer ingreso.
                Si no esperaba este mensaje, ignórelo y avise al administrador.
                """.formatted(nombre, config.urlSistema(), usuario, claveTemporal);
        return enviar(destino, "Alerta Quito: sus credenciales de acceso", texto,
                PlantillaCorreo.credenciales(nombre, config.urlSistema(), usuario, claveTemporal),
                "el correo de credenciales");
    }

    /** RF-26: aviso al administrador de que una cuenta se suspendio por acumular reportes falsos. */
    public boolean enviarAvisoSuspension(String destino, String nombreAdmin, String usuario, String nombreUsuario, int falsos) {
        if (!habilitado()) {
            return false;
        }
        String texto = """
                Hola %s,

                La cuenta de %s (usuario %s) se suspendió automáticamente: acumula %d reportes rechazados como falsos.

                Revísela en Administración > Usuarios. Si corresponde, puede desbloquearla desde ahí.
                """.formatted(nombreAdmin, nombreUsuario, usuario, falsos);
        return enviar(destino, "Alerta Quito: una cuenta fue suspendida por reportes falsos", texto,
                PlantillaCorreo.suspension(nombreAdmin, config.urlSistema(), usuario, nombreUsuario, falsos),
                "el aviso de suspension");
    }

    private boolean enviar(String destino, String asunto, String texto, String html, String descripcion) {
        try {
            MimeMessage mensaje = sender.getObject().createMimeMessage();
            MimeMessageHelper ayuda = new MimeMessageHelper(mensaje, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, "UTF-8");
            ayuda.setFrom(config.remitente(), "Alerta Quito");
            ayuda.setTo(destino);
            ayuda.setSubject(asunto);
            ayuda.setText(texto, html);
            ayuda.addInline(PlantillaCorreo.CID_LOGO, LOGO);
            sender.getObject().send(mensaje);
            return true;
        } catch (Exception e) {
            log.warn("No se pudo enviar {} a {}: {}", descripcion, destino, e.getMessage());
            return false;
        }
    }
}
