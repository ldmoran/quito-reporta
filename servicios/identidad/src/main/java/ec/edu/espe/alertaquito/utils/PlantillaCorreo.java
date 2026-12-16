package ec.edu.espe.alertaquito.utils;

/**
 * Arma el cuerpo HTML de los correos del sistema. Usa tablas y estilos en linea (la unica forma
 * que soportan Gmail, Outlook y los clientes moviles). El logo viaja incrustado en el mensaje
 * (cid:logo), asi se ve aunque el cliente bloquee imagenes remotas. Todo texto variable se escapa.
 */
public final class PlantillaCorreo {

    /** Identificador con el que el servicio incrusta el logo en el mensaje. */
    public static final String CID_LOGO = "logo";

    private static final String AZUL = "#004080";
    private static final String CELESTE = "#006699";
    private static final String FUENTE = "Arial,'Segoe UI',Helvetica,sans-serif";

    private PlantillaCorreo() {
    }

    public static String restablecimiento(String nombre, String usuario, String enlace, int minutos) {
        String cuerpo = parrafo("Hola " + esc(nombre) + ",")
                + parrafo("Recibimos una solicitud para restablecer la contraseña del usuario <b>"
                + esc(usuario) + "</b>. Para elegir una nueva, use el siguiente botón.")
                + boton("Restablecer contraseña", enlace)
                + pequeno("El enlace vence en " + minutos + " minutos y solo se puede usar una vez. "
                + "Si el botón no funciona, copie y pegue esta dirección en su navegador:<br>"
                + "<a href=\"" + esc(enlace) + "\" style=\"color:" + CELESTE + ";word-break:break-all;\">"
                + esc(enlace) + "</a>")
                + pequeno("Si usted no lo solicitó, ignore este mensaje: su contraseña actual no cambia.");
        return pagina("Restablecer su contraseña", cuerpo);
    }

    public static String verificacion(String nombre, String codigo, int minutos) {
        String bloque = "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:6px 0 22px 0;\">"
                + "<tr><td style=\"background:#eef4fa;border:1px solid #c9dcee;border-radius:6px;padding:14px 26px;"
                + "font-size:32px;letter-spacing:8px;font-weight:bold;color:" + AZUL + ";"
                + "font-family:'Courier New',monospace;\">" + esc(codigo) + "</td></tr></table>";
        String cuerpo = parrafo("Hola " + esc(nombre) + ",")
                + parrafo("Para activar su cuenta de Alerta Quito, escriba este código de 6 dígitos en la pantalla de verificación:")
                + bloque
                + pequeno("El código vence en " + minutos + " minutos y admite 5 intentos. No lo comparta con nadie.")
                + pequeno("Si usted no creó esta cuenta, ignore este mensaje.");
        return pagina("Verifique su correo", cuerpo);
    }

    public static String credenciales(String nombre, String urlSistema, String usuario, String claveTemporal) {
        String datos = "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"margin:4px 0 22px 0;font-size:15px;\">"
                + fila("Sistema", esc(urlSistema), false)
                + fila("Usuario", esc(usuario), false)
                + fila("Clave temporal", esc(claveTemporal), true)
                + "</table>";
        String cuerpo = parrafo("Hola " + esc(nombre) + ",")
                + parrafo("El administrador de Alerta Quito creó o restableció su acceso al sistema. "
                + "Estos son sus datos de ingreso:")
                + datos
                + boton("Ingresar al sistema", urlSistema)
                + pequeno("Por seguridad, el sistema le pedirá cambiar esta clave en su primer ingreso.")
                + pequeno("Si no esperaba este mensaje, ignórelo y avise al administrador.");
        return pagina("Sus credenciales de acceso", cuerpo);
    }

    public static String suspension(String nombreAdmin, String urlSistema, String usuario, String nombreUsuario, int falsos) {
        String cuerpo = parrafo("Hola " + esc(nombreAdmin) + ",")
                + parrafo("La cuenta de <b>" + esc(nombreUsuario) + "</b> (usuario " + esc(usuario) + ") se suspendió "
                + "automáticamente porque acumula " + falsos + " reportes rechazados como falsos.")
                + parrafo("Revísela en Administración &gt; Usuarios. Si corresponde, puede desbloquearla desde ahí.")
                + boton("Ir al sistema", urlSistema)
                + pequeno("Este aviso lo envía el sistema; no responda a este correo.");
        return pagina("Cuenta suspendida por reportes falsos", cuerpo);
    }

    private static String pagina(String titulo, String cuerpo) {
        return "<!DOCTYPE html><html lang=\"es\"><head><meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + esc(titulo) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:#f4f4f4;\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"background:#f4f4f4;padding:20px 10px;\"><tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"560\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"width:100%;max-width:560px;background:#ffffff;border:1px solid #dcdcdc;"
                + "font-family:" + FUENTE + ";color:#333333;\">"
                // cabecera: logo y nombre, con una linea azul debajo
                + "<tr><td style=\"padding:20px 28px;border-bottom:3px solid " + AZUL + ";\">"
                + "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\"><tr>"
                + "<td style=\"padding-right:12px;\"><img src=\"cid:" + CID_LOGO + "\" width=\"44\" height=\"44\" "
                + "alt=\"Alerta Quito\" style=\"display:block;border:0;\"></td>"
                + "<td style=\"font-family:" + FUENTE + ";\">"
                + "<div style=\"font-size:20px;font-weight:bold;color:" + AZUL + ";letter-spacing:1px;\">ALERTA QUITO</div>"
                + "<div style=\"font-size:12px;color:#777777;margin-top:2px;\">"
                + "Reporte de incidentes viales y de seguridad</div></td></tr></table></td></tr>"
                // cuerpo
                + "<tr><td style=\"padding:28px 28px 10px 28px;\">"
                + "<h1 style=\"margin:0 0 18px 0;font-size:19px;font-weight:bold;color:#222222;\">" + esc(titulo) + "</h1>"
                + cuerpo + "</td></tr>"
                // pie
                + "<tr><td style=\"padding:16px 28px 22px 28px;border-top:1px solid #e6e6e6;"
                + "font-size:12px;line-height:18px;color:#888888;\">"
                + "Mensaje automático de Alerta Quito. Por favor no responda a este correo.</td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    private static String parrafo(String html) {
        return "<p style=\"margin:0 0 14px 0;font-size:15px;line-height:23px;\">" + html + "</p>";
    }

    private static String pequeno(String html) {
        return "<p style=\"margin:0 0 14px 0;font-size:13px;line-height:20px;color:#666666;\">" + html + "</p>";
    }

    private static String boton(String texto, String enlace) {
        return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:6px 0 20px 0;\"><tr>"
                + "<td style=\"background:" + CELESTE + ";border-radius:3px;\">"
                + "<a href=\"" + esc(enlace) + "\" style=\"display:inline-block;padding:11px 26px;font-size:15px;"
                + "font-weight:bold;color:#ffffff;text-decoration:none;font-family:" + FUENTE + ";\">"
                + esc(texto) + "</a></td></tr></table>";
    }

    private static String fila(String etiqueta, String valor, boolean clave) {
        String estiloValor = clave
                ? "font-family:Consolas,'Courier New',monospace;font-weight:bold;color:#111111;"
                : "color:#333333;";
        return "<tr><td style=\"padding:4px 18px 4px 0;color:#777777;\">" + etiqueta + ":</td>"
                + "<td style=\"padding:4px 0;" + estiloValor + "\">" + valor + "</td></tr>";
    }

    private static String esc(String texto) {
        // Solo los caracteres que rompen el HTML; las tildes y la ñ van tal cual (el correo es UTF-8).
        return (texto == null ? "" : texto)
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
