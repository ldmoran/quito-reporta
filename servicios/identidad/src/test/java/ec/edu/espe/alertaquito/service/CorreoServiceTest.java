package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.config.AppProperties;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CorreoServiceTest {

    @Mock ObjectProvider<JavaMailSender> proveedor;
    @Mock JavaMailSender sender;

    private CorreoService servicio(boolean habilitado) {
        return new CorreoService(proveedor, new AppProperties(
                new AppProperties.Jwt("x".repeat(40), 5), new AppProperties.Almacenamiento("./x"),
                new AppProperties.Cors(List.of()),
                new AppProperties.Correo(habilitado, "no-reply@alertaquito.ec", "http://localhost:4200")));
    }

    private void conServidor() {
        when(proveedor.getIfAvailable()).thenReturn(sender);
        when(proveedor.getObject()).thenReturn(sender);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    }

    /** Mensaje completo ya serializado (incluye las partes de texto y HTML). */
    private String contenido(MimeMessage m) throws Exception {
        m.saveChanges();
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        m.writeTo(salida);
        return salida.toString("UTF-8");
    }

    private MimeMessage enviado() {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void apagadoNoEnviaNada() {
        boolean enviado = servicio(false).enviarCredenciales("a@x.ec", "Ana", "ana", "Temp1234*");

        assertFalse(enviado);
        verifyNoInteractions(sender);
    }

    @Test
    void habilitadoEnviaUsuarioYClaveTemporalAlDestinatario() throws Exception {
        conServidor();

        boolean enviado = servicio(true).enviarCredenciales("ana@quito.ec", "Ana Perez", "ana.perez", "Temp1234*");

        assertTrue(enviado);
        MimeMessage m = enviado();
        assertEquals("ana@quito.ec", ((InternetAddress) m.getAllRecipients()[0]).getAddress());
        InternetAddress remitente = (InternetAddress) m.getFrom()[0];
        assertEquals("no-reply@alertaquito.ec", remitente.getAddress());
        assertEquals("Alerta Quito", remitente.getPersonal());
        String cuerpo = contenido(m);
        assertTrue(cuerpo.contains("ana.perez"));
        assertTrue(cuerpo.contains("Temp1234*"));
    }

    @Test
    void elCorreoLlevaVersionHtmlYVersionDeTextoPlano() throws Exception {
        conServidor();

        servicio(true).enviarCredenciales("ana@quito.ec", "Ana Perez", "ana.perez", "Temp1234*");

        String cuerpo = contenido(enviado());
        assertTrue(cuerpo.contains("multipart/"), "debe ser multipart");
        assertTrue(cuerpo.contains("text/plain"));
        assertTrue(cuerpo.contains("text/html"));
    }

    @Test
    void elLogoViajaIncrustadoEnElMensaje() throws Exception {
        conServidor();

        servicio(true).enviarCredenciales("ana@quito.ec", "Ana Perez", "ana.perez", "Temp1234*");

        String cuerpo = contenido(enviado());
        assertTrue(cuerpo.contains("image/png"));
        assertTrue(cuerpo.contains("Content-ID: <logo>"));
    }

    @Test
    void restablecimientoSeEnvia() throws Exception {
        conServidor();

        boolean enviado = servicio(true).enviarRestablecimiento("ana@quito.ec", "Ana", "ana",
                "http://localhost:4200/restablecer?token=abc123", 30);

        assertTrue(enviado);
        assertTrue(contenido(enviado()).contains("30 minutos"));
    }

    @Test
    void elAvisoDeSuspensionLlegaAlAdministradorConLosDatosDeLaCuenta() throws Exception {
        conServidor();

        boolean enviado = servicio(true).enviarAvisoSuspension("admin@quito.ec", "Admin", "ana.perez", "Ana Perez", 3);

        assertTrue(enviado);
        MimeMessage m = enviado();
        assertEquals("admin@quito.ec", ((InternetAddress) m.getAllRecipients()[0]).getAddress());
        String cuerpo = contenido(m);
        assertTrue(cuerpo.contains("ana.perez"));
        assertTrue(cuerpo.contains("Ana Perez"));
        assertTrue(cuerpo.contains("falsos"));
    }

    @Test
    void elAvisoDeSuspensionNoSeEnviaConElCorreoApagado() {
        assertFalse(servicio(false).enviarAvisoSuspension("admin@quito.ec", "Admin", "ana", "Ana", 3));
        verifyNoInteractions(sender);
    }

    @Test
    void elCodigoDeVerificacionSeEnvia() throws Exception {
        conServidor();

        boolean enviado = servicio(true).enviarCodigoVerificacion("ana@quito.ec", "Ana", "482915", 10);

        assertTrue(enviado);
        String cuerpo = contenido(enviado());
        assertTrue(cuerpo.contains("482915"));
        assertTrue(cuerpo.contains("10 minutos"));
    }

    @Test
    void siElServidorSmtpFallaNoSeLanzaLaExcepcion() {
        conServidor();
        doThrow(new MailSendException("smtp caido")).when(sender).send(any(MimeMessage.class));

        assertFalse(servicio(true).enviarCredenciales("ana@quito.ec", "Ana", "ana", "Temp1234*"));
    }

    @Test
    void habilitadoPeroSinServidorConfiguradoNoEnvia() {
        when(proveedor.getIfAvailable()).thenReturn(null);

        assertFalse(servicio(true).enviarCredenciales("ana@quito.ec", "Ana", "ana", "Temp1234*"));
    }
}
