package ec.edu.espe.alertaquito.controller;

import ec.edu.espe.alertaquito.dto.AuditoriaDTO;
import ec.edu.espe.alertaquito.service.AuditoriaSeguridadService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Auditoria de la base de seguridad, para que el servicio de reportes arme la pantalla unica del administrador. */
@RestController
@RequestMapping("/api/interno/auditoria")
@PreAuthorize("hasRole('ADMINI')")
public class AuditoriaInternaController {

    private final AuditoriaSeguridadService auditoria;

    public AuditoriaInternaController(AuditoriaSeguridadService auditoria) {
        this.auditoria = auditoria;
    }

    @GetMapping
    public List<AuditoriaDTO> buscar(@RequestParam(required = false) String tabla,
                                     @RequestParam(required = false) String accion,
                                     @RequestParam(required = false) String usuario,
                                     @RequestParam(defaultValue = "100") int limite) {
        return auditoria.buscar(tabla, accion, usuario, limite);
    }

    @GetMapping("/tablas")
    public List<String> tablas() {
        return auditoria.tablas();
    }

    @GetMapping("/historial")
    public List<Map<String, Object>> historial(@RequestParam String tabla, @RequestParam String idRegistro) {
        return auditoria.historial(tabla, idRegistro);
    }
}
