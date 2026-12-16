package ec.edu.espe.alertaquito.service.impl;

import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.dto.CrearReporteRequest;
import ec.edu.espe.alertaquito.dto.ReporteDetalleDTO;
import ec.edu.espe.alertaquito.dto.ReporteResumenDTO;
import ec.edu.espe.alertaquito.dto.ReportesCercanosDTO;
import ec.edu.espe.alertaquito.entity.negocio.*;
import ec.edu.espe.alertaquito.exception.RecursoNoEncontradoException;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import ec.edu.espe.alertaquito.repository.negocio.*;
import ec.edu.espe.alertaquito.service.AccesosDenegados;
import ec.edu.espe.alertaquito.service.AlmacenamientoService;
import ec.edu.espe.alertaquito.service.IdentidadClient;
import ec.edu.espe.alertaquito.service.AuditoriaSesionNegocio;
import ec.edu.espe.alertaquito.service.ReporteService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional(transactionManager = "negocioTransactionManager")
public class ReporteServiceImpl implements ReporteService {

    private static final List<EstadoReporte> ABIERTOS =
            List.of(EstadoReporte.REGISTRADO, EstadoReporte.EN_REVISION, EstadoReporte.EN_ATENCION);
    private static final int MAX_COMENTARIO = 500;
    /** RF-26: a los 3 reportes rechazados como falsos la cuenta se suspende. */
    static final int FALSOS_PARA_SUSPENDER = 3;
    /** ~0,0015 grados son unos 165 m: un cuadro, no un circulo exacto; basta para avisar de un posible duplicado. */
    private static final double RADIO_GRADOS = 0.0015;
    private static final int RADIO_METROS = 165;
    private static final long VENTANA_HORAS_DUPLICADOS = 48;

    @PersistenceContext(unitName = "negocio")
    private EntityManager em;

    private final ReporteRepository reportes;
    private final TipoIncidenteRepository tipos;
    private final UsuarioRepository usuarios;
    private final EvidenciaRepository evidencias;
    private final HistorialEstadoRepository historial;
    private final FuncionarioRepository funcionarios;
    private final AlmacenamientoService almacenamiento;
    private final AuditoriaSesionNegocio auditoria;
    private final AccesosDenegados accesosDenegados;
    private final IdentidadClient identidad;

    public ReporteServiceImpl(ReporteRepository reportes, TipoIncidenteRepository tipos, UsuarioRepository usuarios,
                              EvidenciaRepository evidencias, HistorialEstadoRepository historial,
                              FuncionarioRepository funcionarios, AlmacenamientoService almacenamiento,
                              AuditoriaSesionNegocio auditoria, AccesosDenegados accesosDenegados,
                              IdentidadClient identidad) {
        this.reportes = reportes;
        this.tipos = tipos;
        this.usuarios = usuarios;
        this.evidencias = evidencias;
        this.historial = historial;
        this.funcionarios = funcionarios;
        this.almacenamiento = almacenamiento;
        this.auditoria = auditoria;
        this.accesosDenegados = accesosDenegados;
        this.identidad = identidad;
    }

    @Override
    public ReporteDetalleDTO crear(CrearReporteRequest datos, MultipartFile foto, UsuarioAutenticado usuario) {
        TipoIncidente tipo = tipos.findById(datos.idTipoIncidente())
                .filter(t -> "A".equals(t.getEstado()))
                .orElseThrow(() -> new RecursoNoEncontradoException("El tipo de incidente no existe o esta inactivo."));
        boolean hayFoto = foto != null && !foto.isEmpty();
        // Una emergencia no debe esperar por una foto: se puede enviar sin ella y adjuntarla despues.
        if (!hayFoto && !Boolean.TRUE.equals(tipo.getEsEmergencia())) {
            throw new ReglaNegocioException("La foto es obligatoria para este tipo de incidente. "
                    + "Solo en una emergencia puede enviar el reporte sin foto.");
        }

        Reporte r = new Reporte();
        r.setCiudadano(usuarios.getReferenceById(usuario.idUsuario()));
        r.setTipoIncidente(tipo);
        r.setDescripcion(datos.descripcion());

        Ubicacion ubicacion = new Ubicacion();
        ubicacion.setReporte(r);
        ubicacion.setLatitud(datos.latitud());
        ubicacion.setLongitud(datos.longitud());
        ubicacion.setDireccion(datos.direccion());
        ubicacion.setReferencia(datos.referencia());
        r.setUbicacion(ubicacion);

        reportes.saveAndFlush(r);   // aqui actuan los triggers: codigo, prioridad, derivacion, historial
        if (hayFoto) {
            guardarEvidencia(r, foto, Evidencia.CREACION, usuario.usuario());
        }
        return armarDetalle(r);
    }

    @Override
    @Transactional(transactionManager = "negocioTransactionManager", readOnly = true)
    public List<ReporteResumenDTO> misReportes(UsuarioAutenticado usuario) {
        return reportes.buscarDelCiudadano(usuario.idUsuario()).stream().map(ReporteResumenDTO::desde).toList();
    }

    @Override
    @Transactional(transactionManager = "negocioTransactionManager", readOnly = true)
    public List<ReporteResumenDTO> bandeja(boolean incluirCerrados, UsuarioAutenticado usuario) {
        Funcionario f = funcionarioActivo(usuario);
        List<EstadoReporte> estados = incluirCerrados ? List.of(EstadoReporte.values()) : ABIERTOS;
        return reportes.buscarDeEntidad(f.getEntidad().getIdEntidad(), estados).stream()
                .map(ReporteResumenDTO::desde).toList();
    }

    @Override
    @Transactional(transactionManager = "negocioTransactionManager", readOnly = true)
    public ReporteDetalleDTO detalle(Long idReporte, UsuarioAutenticado usuario) {
        Reporte r = buscar(idReporte);
        verificarAcceso(r, usuario);
        return armarDetalle(r);
    }

    @Override
    public ReporteDetalleDTO cambiarEstado(Long idReporte, EstadoReporte nuevoEstado, String comentario,
                                           String motivoRechazo, String codigoOriginal,
                                           MultipartFile foto, UsuarioAutenticado usuario) {
        Funcionario f = funcionarioActivo(usuario, idReporte);
        Reporte r = buscar(idReporte);
        if (!r.getTipoIncidente().getEntidad().getIdEntidad().equals(f.getEntidad().getIdEntidad())) {
            throw denegar(idReporte, usuario, "Intento de cambiar el estado de un reporte de otra entidad");
        }
        if (comentario != null && comentario.length() > MAX_COMENTARIO) {
            throw new ReglaNegocioException("El comentario no puede superar " + MAX_COMENTARIO + " caracteres.");
        }
        if (nuevoEstado == EstadoReporte.RECHAZADO && (comentario == null || comentario.isBlank())) {
            throw new ReglaNegocioException("Para rechazar un reporte debe indicar el motivo.");
        }
        String motivo = null;
        if (nuevoEstado == EstadoReporte.RECHAZADO) {
            motivo = motivoRechazo == null ? "" : motivoRechazo.trim().toUpperCase();
            if (!motivo.equals("FALSO") && !motivo.equals("DUPLICADO")) {
                throw new ReglaNegocioException("Indique si el reporte se rechaza por falso o por duplicado.");
            }
            if (motivo.equals("DUPLICADO")) {
                if (codigoOriginal == null || codigoOriginal.isBlank()) {
                    throw new ReglaNegocioException("Para rechazar un duplicado indique el código del reporte original.");
                }
                Reporte original = reportes.findByCodigo(codigoOriginal.trim().toUpperCase())
                        .orElseThrow(() -> new ReglaNegocioException("No existe un reporte con el código " + codigoOriginal.trim() + "."));
                if (original.getIdReporte().equals(r.getIdReporte())) {
                    throw new ReglaNegocioException("El reporte original no puede ser el mismo reporte.");
                }
                r.setIdReporteOriginal(original.getIdReporte());
            }
            r.setMotivoRechazo(motivo);
        }
        if (nuevoEstado == EstadoReporte.RESUELTO && (foto == null || foto.isEmpty())) {
            throw new ReglaNegocioException("No se puede resolver un reporte sin foto de evidencia.");
        }

        auditoria.marcarNegocio(usuario.usuario());
        if (foto != null && !foto.isEmpty()) {
            // La evidencia va ANTES del cambio de estado: el trigger la exige para RESOLVER.
            guardarEvidencia(r, foto, Evidencia.RESOLUCION, usuario.usuario());
            evidencias.flush();
        }
        r.setEstado(nuevoEstado);
        r.setComentarioEstado(comentario);
        r.setActualizadoPor(usuario.usuario());
        reportes.saveAndFlush(r);   // aqui actuan los triggers: transicion valida e historial
        em.refresh(r);              // relee fecha_actualizacion, que cambia por trigger
        if ("FALSO".equals(motivo)) {
            suspenderSiAcumulaFalsos(r);
        }
        return armarDetalle(r);
    }

    @Override
    public ReporteDetalleDTO adjuntarFoto(Long idReporte, MultipartFile foto, UsuarioAutenticado usuario) {
        Reporte r = buscar(idReporte);
        if (!r.getCiudadano().getIdUsuario().equals(usuario.idUsuario())) {
            throw denegar(idReporte, usuario, "Intento de adjuntar una foto a un reporte ajeno");
        }
        if (foto == null || foto.isEmpty()) {
            throw new ReglaNegocioException("Seleccione la foto que desea adjuntar.");
        }
        if (evidencias.existsByReporteIdReporteAndTipo(idReporte, Evidencia.CREACION)) {
            throw new ReglaNegocioException("Este reporte ya tiene su foto.");
        }
        if (!ABIERTOS.contains(r.getEstado())) {
            throw new ReglaNegocioException("El reporte ya esta cerrado: no se le pueden agregar fotos.");
        }
        guardarEvidencia(r, foto, Evidencia.CREACION, usuario.usuario());
        return armarDetalle(r);
    }

    @Override
    @Transactional(transactionManager = "negocioTransactionManager", readOnly = true)
    public ReportesCercanosDTO cercanos(Integer idTipoIncidente, BigDecimal latitud, BigDecimal longitud) {
        BigDecimal d = BigDecimal.valueOf(RADIO_GRADOS);
        List<Reporte> cerca = reportes.buscarCercanos(idTipoIncidente, ABIERTOS,
                LocalDateTime.now().minusHours(VENTANA_HORAS_DUPLICADOS),
                latitud.subtract(d), latitud.add(d), longitud.subtract(d), longitud.add(d));
        return new ReportesCercanosDTO(cerca.size(), cerca.isEmpty() ? null : cerca.get(0).getFechaCreacion(),
                RADIO_METROS);
    }

    @Override
    @Transactional(transactionManager = "negocioTransactionManager", readOnly = true)
    public ArchivoEvidencia archivoEvidencia(Long idReporte, Long idEvidencia, UsuarioAutenticado usuario) {
        Reporte r = buscar(idReporte);
        verificarAcceso(r, usuario);
        Evidencia e = evidencias.findById(idEvidencia)
                .filter(ev -> ev.getReporte().getIdReporte().equals(idReporte))
                .orElseThrow(() -> new RecursoNoEncontradoException("Evidencia inexistente."));
        return new ArchivoEvidencia(almacenamiento.cargar(e.getRutaArchivo()), e.getContentType());
    }

    // ------------------------------------------------------------------

    private void guardarEvidencia(Reporte r, MultipartFile foto, String tipo, String usuario) {
        AlmacenamientoService.Guardado g = almacenamiento.guardar(foto);
        Evidencia e = new Evidencia();
        e.setReporte(r);
        e.setTipo(tipo);
        e.setNombreArchivo(g.nombreOriginal());
        e.setRutaArchivo(g.ruta());
        e.setContentType(g.contentType());
        e.setSubidoPor(usuario);
        evidencias.save(e);
    }

    private Reporte buscar(Long id) {
        return reportes.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Reporte inexistente."));
    }

    private Funcionario funcionarioActivo(UsuarioAutenticado usuario) {
        return funcionarioActivo(usuario, null);
    }

    private Funcionario funcionarioActivo(UsuarioAutenticado usuario, Long idReporte) {
        return funcionarios.findByUsuarioIdUsuarioAndEstado(usuario.idUsuario(), "A")
                .orElseThrow(() -> idReporte == null ? new AccessDeniedException("No es un funcionario activo.")
                        : denegar(idReporte, usuario, "Intento de atender un reporte sin ser un funcionario activo"));
    }

    /** RNF-08: todo acceso no autorizado a un reporte queda en la auditoria (con quien, cuando y a cual). */
    private AccessDeniedException denegar(Long idReporte, UsuarioAutenticado usuario, String detalle) {
        accesosDenegados.registrar(idReporte, usuario.usuario(), detalle);
        return new AccessDeniedException(detalle);
    }

    /** RF-26: al tercer reporte rechazado como falso, identidad suspende la cuenta y avisa a los administradores. */
    private void suspenderSiAcumulaFalsos(Reporte r) {
        long falsos = reportes.countByCiudadanoIdUsuarioAndEstadoAndMotivoRechazo(
                r.getCiudadano().getIdUsuario(), EstadoReporte.RECHAZADO, "FALSO");
        if (falsos >= FALSOS_PARA_SUSPENDER) {
            identidad.suspenderPorReportesFalsos(r.getCiudadano().getIdUsuarioSeguridad(), (int) falsos);
        }
    }

    /** Dueño del reporte, funcionario de la entidad competente o administrador. */
    private void verificarAcceso(Reporte r, UsuarioAutenticado usuario) {
        if (usuario.tienePerfil(UsuarioAutenticado.ADMINISTRADOR)
                || r.getCiudadano().getIdUsuario().equals(usuario.idUsuario())) {
            return;
        }
        if (usuario.tienePerfil(UsuarioAutenticado.FUNCIONARIO)) {
            boolean esDeSuEntidad = funcionarios.findByUsuarioIdUsuarioAndEstado(usuario.idUsuario(), "A")
                    .map(f -> f.getEntidad().getIdEntidad().equals(r.getTipoIncidente().getEntidad().getIdEntidad()))
                    .orElse(false);
            if (esDeSuEntidad) {
                return;
            }
        }
        throw denegar(r.getIdReporte(), usuario, "Intento de ver un reporte sin autorizacion");
    }

    private ReporteDetalleDTO armarDetalle(Reporte r) {
        var hist = historial.findByIdReporteOrderByIdHistorial(r.getIdReporte()).stream()
                .map(h -> new ReporteDetalleDTO.Historial(h.getEstadoAnterior(), h.getEstadoNuevo(),
                        h.getUsuarioAccion(), h.getComentario(), h.getFecha()))
                .toList();
        var evid = evidencias.findByReporteIdReporteOrderByFecha(r.getIdReporte()).stream()
                .map(e -> new ReporteDetalleDTO.Evidencia(e.getIdEvidencia(), e.getTipo(), e.getNombreArchivo(),
                        e.getSubidoPor(), e.getFecha()))
                .toList();
        return new ReporteDetalleDTO(ReporteResumenDTO.desde(r), r.getUbicacion().getReferencia(),
                r.getCiudadano().getNombreCompleto(), r.getTipoIncidente().getEntidad().getNombre(), hist, evid);
    }
}
