package ec.edu.espe.alertaquito.repository.seguridad;

import ec.edu.espe.alertaquito.entity.seguridad.VerificacionCorreo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface VerificacionCorreoRepository extends JpaRepository<VerificacionCorreo, Long> {

    /** El código vigente más reciente: no usado y que todavía no venció. */
    Optional<VerificacionCorreo> findFirstByUsuarioIdUsuarioAndUsadoFalseAndFechaExpiracionAfterOrderByFechaCreacionDesc(
            Integer idUsuario, LocalDateTime ahora);

    long countByUsuarioIdUsuarioAndFechaCreacionAfter(Integer idUsuario, LocalDateTime desde);

    /** Anula los códigos pendientes (al pedir uno nuevo o al verificar la cuenta). */
    @Modifying
    @Query("update VerificacionCorreo v set v.usado = true where v.usuario.idUsuario = :idUsuario and v.usado = false")
    int anularPendientes(@Param("idUsuario") Integer idUsuario);
}
