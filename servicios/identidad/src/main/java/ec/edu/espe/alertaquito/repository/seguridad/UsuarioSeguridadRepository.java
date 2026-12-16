package ec.edu.espe.alertaquito.repository.seguridad;

import ec.edu.espe.alertaquito.entity.seguridad.UsuarioSeguridad;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UsuarioSeguridadRepository extends JpaRepository<UsuarioSeguridad, Integer> {

    Optional<UsuarioSeguridad> findByUsuario(String usuario);

    Optional<UsuarioSeguridad> findByCorreoIgnoreCase(String correo);

    boolean existsByCorreoIgnoreCaseAndIdUsuarioNot(String correo, Integer idUsuario);

    boolean existsByUsuario(String usuario);

    /** Administradores activos: a ellos se les avisa de una suspension (RF-26). */
    @org.springframework.data.jpa.repository.Query(
            "select distinct u from UsuarioSeguridad u join u.perfiles p where p.codigo = 'ADMINI' and u.estado = 'A'")
    java.util.List<UsuarioSeguridad> administradoresActivos();

    boolean existsByCorreo(String correo);

    /** Buscador del administrador: por usuario, nombre o correo (sin distinguir mayusculas), maximo 50. */
    @org.springframework.data.jpa.repository.Query(
            "select u from UsuarioSeguridad u where lower(u.usuario) like lower(concat('%', :q, '%')) " +
            "or lower(u.nombreCompleto) like lower(concat('%', :q, '%')) " +
            "or lower(u.correo) like lower(concat('%', :q, '%')) order by u.usuario")
    java.util.List<UsuarioSeguridad> buscar(@org.springframework.data.repository.query.Param("q") String q,
                                            org.springframework.data.domain.Pageable pagina);
}
