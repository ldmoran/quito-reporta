package ec.edu.espe.alertaquito.service;

import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.dto.CrearReporteRequest;
import ec.edu.espe.alertaquito.dto.ReporteDetalleDTO;
import ec.edu.espe.alertaquito.dto.ReporteResumenDTO;
import ec.edu.espe.alertaquito.dto.ReportesCercanosDTO;
import ec.edu.espe.alertaquito.entity.negocio.EstadoReporte;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.List;

public interface ReporteService {

    /**
     * RF-01 / RF-04: crea el reporte con su ubicacion. La foto es obligatoria, salvo en los tipos de emergencia,
     * donde pedirla podria retrasar la ayuda: ahi puede enviarse despues con {@link #adjuntarFoto}.
     */
    ReporteDetalleDTO crear(CrearReporteRequest datos, MultipartFile foto, UsuarioAutenticado usuario);

    /** RF-05: los reportes del ciudadano con su estado actual. */
    List<ReporteResumenDTO> misReportes(UsuarioAutenticado usuario);

    /** Bandeja del funcionario: reportes derivados a su entidad, emergencias primero. */
    List<ReporteResumenDTO> bandeja(boolean incluirCerrados, UsuarioAutenticado usuario);

    ReporteDetalleDTO detalle(Long idReporte, UsuarioAutenticado usuario);

    /**
     * RF-04: cambia el estado; para RESUELTO exige foto de resolucion. Para RECHAZADO exige el motivo escrito, si es
     * FALSO o DUPLICADO (y en ese caso el codigo del reporte original) y, al tercer falso de una misma persona, la
     * suspende (RF-26).
     */
    ReporteDetalleDTO cambiarEstado(Long idReporte, EstadoReporte nuevoEstado, String comentario,
                                    String motivoRechazo, String codigoOriginal,
                                    MultipartFile foto, UsuarioAutenticado usuario);

    /** El ciudadano adjunta la foto de un reporte de emergencia que envio sin ella. Solo una vez y solo el dueño. */
    ReporteDetalleDTO adjuntarFoto(Long idReporte, MultipartFile foto, UsuarioAutenticado usuario);

    /** Aviso de posible duplicado: reportes abiertos del mismo tipo muy cerca del punto indicado. */
    ReportesCercanosDTO cercanos(Integer idTipoIncidente, BigDecimal latitud, BigDecimal longitud);

    ArchivoEvidencia archivoEvidencia(Long idReporte, Long idEvidencia, UsuarioAutenticado usuario);

    record ArchivoEvidencia(Resource recurso, String contentType) {
    }
}
