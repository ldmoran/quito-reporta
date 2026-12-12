package ec.edu.espe.alertaquito.entity.seguridad;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Código de verificación del correo al registrarse. Solo se guarda su HMAC, nunca el código en claro. */
@Entity
@Table(name = "verificacion_correo")
@Getter
@Setter
@NoArgsConstructor
public class VerificacionCorreo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long idVerificacion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_usuario")
    private UsuarioSeguridad usuario;

    @Column(length = 64)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    private String codigoHash;

    private Short intentos;

    private LocalDateTime fechaCreacion;

    private LocalDateTime fechaExpiracion;

    private Boolean usado;
}
