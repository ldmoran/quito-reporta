package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;
import ec.edu.espe.alertaquito.entity.seguridad.VerificacionCorreo;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import ec.edu.espe.alertaquito.repository.seguridad.UsuarioSeguridadRepository;
import ec.edu.espe.alertaquito.repository.seguridad.VerificacionCorreoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VerificacionCuentaServiceTest {

    @Mock UsuarioSeguridadRepository usuarios;
    @Mock VerificacionCorreoRepository codigos;
    @Mock AuditoriaSesionSeguridad auditoria;
    @Mock CorreoService correo;

    VerificacionCuentaService servicio;
    UsuarioSeguridad usuario;

    @BeforeEach
    void preparar() {
        servicio = new VerificacionCuentaService(usuarios, codigos, auditoria, correo, "pepper-de-prueba-0123456789abcdef");
        usuario = new UsuarioSeguridad();
        usuario.setIdUsuario(7);
        usuario.setUsuario("ana");
        usuario.setNombreCompleto("Ana Pérez");
        usuario.setCorreo("ana@x.ec");
        usuario.setEstado("A");
        usuario.setCorreoVerificado(false);
    }

    private VerificacionCorreo vigente(String codigo, int intentos) {
        VerificacionCorreo v = new VerificacionCorreo();
        v.setUsuario(usuario);
        v.setCodigoHash(servicio.hash(codigo));
        v.setIntentos((short) intentos);
        v.setUsado(false);
        v.setFechaExpiracion(LocalDateTime.now().plusMinutes(5));
        return v;
    }

    private void hayCodigoVigente(VerificacionCorreo v) {
        when(codigos.findFirstByUsuarioIdUsuarioAndUsadoFalseAndFechaExpiracionAfterOrderByFechaCreacionDesc(
                eq(7), any(LocalDateTime.class))).thenReturn(Optional.ofNullable(v));
    }

    @Test
    void sinCorreoHabilitadoLaCuentaSeDaPorVerificada() {
        when(usuarios.findById(7)).thenReturn(Optional.of(usuario));
        when(correo.habilitado()).thenReturn(false);

        servicio.iniciar(7);

        assertTrue(usuario.getCorreoVerificado());
        verify(correo, never()).enviarCodigoVerificacion(anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void conCorreoGuardaSoloElHashYEnviaElCodigoDeSeisDigitos() {
        when(usuarios.findById(7)).thenReturn(Optional.of(usuario));
        when(correo.habilitado()).thenReturn(true);

        servicio.iniciar(7);

        ArgumentCaptor<String> enviado = ArgumentCaptor.forClass(String.class);
        verify(correo).enviarCodigoVerificacion(eq("ana@x.ec"), eq("Ana Pérez"), enviado.capture(), eq(10));
        assertTrue(enviado.getValue().matches("\\d{6}"));

        ArgumentCaptor<VerificacionCorreo> guardado = ArgumentCaptor.forClass(VerificacionCorreo.class);
        verify(codigos).save(guardado.capture());
        assertEquals(servicio.hash(enviado.getValue()), guardado.getValue().getCodigoHash());
        assertNotEquals(enviado.getValue(), guardado.getValue().getCodigoHash(), "nunca se guarda el codigo en claro");
        assertEquals(64, guardado.getValue().getCodigoHash().length());
        assertFalse(usuario.getCorreoVerificado(), "sigue pendiente hasta que ingrese el codigo");
    }

    @Test
    void elCodigoCorrectoVerificaLaCuentaYAnulaLosDemas() {
        when(usuarios.findByUsuario("ana")).thenReturn(Optional.of(usuario));
        hayCodigoVigente(vigente("123456", 0));

        servicio.verificar("ana", "123456");

        assertTrue(usuario.getCorreoVerificado());
        verify(codigos).anularPendientes(7);
    }

    @Test
    void unCodigoIncorrectoSumaUnIntentoYDiceCuantosQuedan() {
        VerificacionCorreo v = vigente("123456", 0);
        when(usuarios.findByUsuario("ana")).thenReturn(Optional.of(usuario));
        hayCodigoVigente(v);

        var e = assertThrows(ReglaNegocioException.class, () -> servicio.verificar("ana", "654321"));

        assertEquals(1, v.getIntentos().intValue());
        assertTrue(e.getMessage().contains("4 intentos"));
        assertFalse(usuario.getCorreoVerificado());
        verify(codigos).save(v);
    }

    @Test
    void alQuintoIntentoFallidoElCodigoQuedaInutilizado() {
        VerificacionCorreo v = vigente("123456", 4);
        when(usuarios.findByUsuario("ana")).thenReturn(Optional.of(usuario));
        hayCodigoVigente(v);

        var e = assertThrows(ReglaNegocioException.class, () -> servicio.verificar("ana", "000000"));

        assertTrue(v.getUsado());
        assertTrue(e.getMessage().contains("código nuevo"));
        assertFalse(usuario.getCorreoVerificado());
    }

    @Test
    void sinCodigoVigenteOConUsuarioInexistenteLaRespuestaEsLaMisma() {
        when(usuarios.findByUsuario("ana")).thenReturn(Optional.of(usuario));
        when(usuarios.findByUsuario("nadie")).thenReturn(Optional.empty());
        hayCodigoVigente(null);

        var a = assertThrows(ReglaNegocioException.class, () -> servicio.verificar("ana", "123456"));
        var b = assertThrows(ReglaNegocioException.class, () -> servicio.verificar("nadie", "123456"));

        assertEquals(a.getMessage(), b.getMessage(), "no debe revelar si la cuenta existe");
    }

    @Test
    void unaCuentaYaVerificadaNoRompeNiVuelveAContarIntentos() {
        usuario.setCorreoVerificado(true);
        when(usuarios.findByUsuario("ana")).thenReturn(Optional.of(usuario));

        assertDoesNotThrow(() -> servicio.verificar("ana", "123456"));

        verifyNoInteractions(codigos);
    }

    @Test
    void reenviarTieneUnTopeDeEnviosPorHora() {
        when(usuarios.findByUsuario("ana")).thenReturn(Optional.of(usuario));
        when(codigos.countByUsuarioIdUsuarioAndFechaCreacionAfter(eq(7), any(LocalDateTime.class))).thenReturn(3L);

        servicio.reenviar("ana");

        verify(correo, never()).enviarCodigoVerificacion(anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void reenviarNoHaceNadaSiLaCuentaNoExisteOYaEstaVerificada() {
        when(usuarios.findByUsuario("nadie")).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> servicio.reenviar("nadie"));
        usuario.setCorreoVerificado(true);
        when(usuarios.findByUsuario("ana")).thenReturn(Optional.of(usuario));
        assertDoesNotThrow(() -> servicio.reenviar("ana"));

        verifyNoInteractions(correo);
    }
}
