package ec.edu.espe.alertaquito.service.impl;

import ec.edu.espe.alertaquito.dto.ActualizarCuentaRequest;
import ec.edu.espe.alertaquito.dto.CrearCuentaRequest;
import ec.edu.espe.alertaquito.dto.CuentaCreadaDTO;
import ec.edu.espe.alertaquito.dto.CuentaDTO;
import ec.edu.espe.alertaquito.service.IdentidadClient;

import ec.edu.espe.alertaquito.auth.security.UsuarioAutenticado;
import ec.edu.espe.alertaquito.dto.FuncionarioCreadoDTO;
import ec.edu.espe.alertaquito.dto.FuncionarioDTO;
import ec.edu.espe.alertaquito.dto.RegistrarFuncionarioRequest;
import ec.edu.espe.alertaquito.entity.negocio.Entidad;
import ec.edu.espe.alertaquito.entity.negocio.Funcionario;
import ec.edu.espe.alertaquito.entity.negocio.Usuario;
import ec.edu.espe.alertaquito.exception.RecursoNoEncontradoException;
import ec.edu.espe.alertaquito.exception.ReglaNegocioException;
import ec.edu.espe.alertaquito.repository.negocio.EntidadRepository;
import ec.edu.espe.alertaquito.repository.negocio.FuncionarioRepository;
import ec.edu.espe.alertaquito.repository.negocio.UsuarioRepository;
import ec.edu.espe.alertaquito.service.AuditoriaSesionNegocio;
import ec.edu.espe.alertaquito.service.FuncionarioAdminService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Un funcionario vive en DOS servicios: la cuenta (usuario, clave, acceso) en identidad y la designacion a una
 * entidad aqui, en la base de negocio. No comparten transaccion: se crea primero la cuenta (llamada HTTP a
 * identidad) y, si la parte de negocio falla, se deshace a mano (compensacion).
 */
@Service
public class FuncionarioAdminServiceImpl implements FuncionarioAdminService {

    private final IdentidadClient identidad;
    private final EntidadRepository entidades;
    private final UsuarioRepository usuarios;
    private final FuncionarioRepository funcionarios;
    private final AuditoriaSesionNegocio auditoria;
    private final TransactionTemplate lectura;
    private final TransactionTemplate escritura;

    public FuncionarioAdminServiceImpl(IdentidadClient identidad, EntidadRepository entidades,
                                       UsuarioRepository usuarios, FuncionarioRepository funcionarios,
                                       AuditoriaSesionNegocio auditoria,
                                       @Qualifier("negocioTransactionManager") PlatformTransactionManager negocioTm) {
        this.identidad = identidad;
        this.entidades = entidades;
        this.usuarios = usuarios;
        this.funcionarios = funcionarios;
        this.auditoria = auditoria;
        this.escritura = new TransactionTemplate(negocioTm);
        this.lectura = new TransactionTemplate(negocioTm);
        this.lectura.setReadOnly(true);
    }

    @Override
    public List<FuncionarioDTO> listar() {
        List<Funcionario> lista = lectura.execute(s -> {
            List<Funcionario> todos = funcionarios.findAllByOrderByIdFuncionarioDesc();
            todos.forEach(f -> {   // inicializa lo perezoso dentro de la transaccion
                f.getUsuario().getNombreCompleto();
                f.getEntidad().getCodigo();
            });
            return todos;
        });
        var cedulas = identidad.cedulas(lista.stream().map(f -> f.getUsuario().getIdUsuarioSeguridad()).toList());
        return lista.stream().map(f -> FuncionarioDTO.desde(f, cedulas.get(f.getUsuario().getIdUsuarioSeguridad()))).toList();
    }

    @Override
    public FuncionarioCreadoDTO registrar(RegistrarFuncionarioRequest datos, UsuarioAutenticado admin) {
        Entidad entidad = lectura.execute(s -> entidades.findById(datos.idEntidad()))
                .filter(e -> "A".equals(e.getEstado()))
                .orElseThrow(() -> new RecursoNoEncontradoException("La entidad no existe o esta inactiva."));

        // Identidad genera la clave temporal si no llega una, envia el correo y la marca como temporal.
        CuentaCreadaDTO creada = identidad.crearCuenta(new CrearCuentaRequest(datos.nombreCompleto(), datos.cedula(),
                datos.correo(), datos.usuario(), datos.password(), UsuarioAutenticado.FUNCIONARIO));
        CuentaDTO creado = creada.cuenta();
        FuncionarioDTO dto;
        try {
            dto = escritura.execute(s -> {
                auditoria.marcarNegocio(admin.usuario());
                Usuario ficha = new Usuario();
                ficha.setIdUsuarioSeguridad(creado.id());
                ficha.setUsuario(creado.usuario());
                ficha.setNombreCompleto(creado.nombreCompleto());
                ficha.setCorreo(creado.correo());
                usuarios.save(ficha);

                Funcionario f = new Funcionario();
                f.setUsuario(ficha);
                f.setEntidad(entidades.getReferenceById(entidad.getIdEntidad()));
                f.setCargo(datos.cargo());
                f.setEstado("A");
                funcionarios.saveAndFlush(f);
                return FuncionarioDTO.desde(f, creado.cedula());
            });
        } catch (RuntimeException e) {
            try {
                identidad.eliminarCuenta(creado.id());
            } catch (RuntimeException compensacionFallida) {
                e.addSuppressed(compensacionFallida);
            }
            throw e;
        }
        return new FuncionarioCreadoDTO(dto, creada.clave(), creada.correoEnviado());
    }

    @Override
    public FuncionarioDTO actualizar(Integer idFuncionario, ec.edu.espe.alertaquito.dto.ActualizarFuncionarioRequest datos,
                                     UsuarioAutenticado admin) {
        Funcionario actual = lectura.execute(s -> {
            Funcionario f = funcionarios.findById(idFuncionario)
                    .orElseThrow(() -> new RecursoNoEncontradoException("Funcionario inexistente."));
            f.getUsuario().getIdUsuarioSeguridad();
            f.getEntidad().getIdEntidad();
            return f;
        });
        Integer idSeguridad = actual.getUsuario().getIdUsuarioSeguridad();
        boolean cambiaEntidad = !actual.getEntidad().getIdEntidad().equals(datos.idEntidad());
        if (cambiaEntidad) {
            Entidad nueva = lectura.execute(s -> entidades.findById(datos.idEntidad()))
                    .orElseThrow(() -> new RecursoNoEncontradoException("La entidad no existe."));
            if (!"A".equals(nueva.getEstado())) {
                throw new ReglaNegocioException("La entidad " + nueva.getCodigo() + " esta inactiva.");
            }
        }

        // Primero identidad (valida el correo unico); luego la ficha y la designacion en negocio.
        CuentaDTO cuenta = identidad.actualizarCuenta(idSeguridad, new ActualizarCuentaRequest(
                datos.nombreCompleto().trim(), datos.cedula(), datos.correo().trim()));
        return escritura.execute(s -> {
            auditoria.marcarNegocio(admin.usuario());
            Funcionario f = funcionarios.findById(idFuncionario).orElseThrow();
            f.getUsuario().setNombreCompleto(cuenta.nombreCompleto());
            f.getUsuario().setCorreo(cuenta.correo());
            usuarios.save(f.getUsuario());
            f.setCargo(datos.cargo());
            if (cambiaEntidad) {
                f.setEntidad(entidades.getReferenceById(datos.idEntidad()));
            }
            funcionarios.saveAndFlush(f);
            f.getEntidad().getCodigo();
            return FuncionarioDTO.desde(f, cuenta.cedula());
        });
    }

    @Override
    public FuncionarioDTO darDeAlta(Integer idFuncionario, UsuarioAutenticado admin) {
        Funcionario actual = lectura.execute(s -> {
            Funcionario f = funcionarios.findById(idFuncionario)
                    .orElseThrow(() -> new RecursoNoEncontradoException("Funcionario inexistente."));
            f.getUsuario().getIdUsuarioSeguridad();
            f.getEntidad().getEstado();
            return f;
        });
        if (!"A".equals(actual.getEntidad().getEstado())) {
            throw new ReglaNegocioException("No se puede dar de alta: la entidad " + actual.getEntidad().getCodigo()
                    + " esta inactiva. Active la entidad o cambie al funcionario de entidad.");
        }
        Integer idSeguridad = actual.getUsuario().getIdUsuarioSeguridad();
        // Primero la designacion y luego el acceso, al reves que la baja: nunca queda alguien con acceso sin designacion.
        escritura.executeWithoutResult(s -> {
            auditoria.marcarNegocio(admin.usuario());
            Funcionario f = funcionarios.findById(idFuncionario).orElseThrow();
            f.setEstado("A");
            funcionarios.save(f);
        });
        CuentaDTO cuenta = identidad.cambiarEstado(idSeguridad, true);
        return lectura.execute(s -> {
            Funcionario f = funcionarios.findById(idFuncionario).orElseThrow();
            f.getUsuario().getNombreCompleto();
            f.getEntidad().getCodigo();
            return FuncionarioDTO.desde(f, cuenta.cedula());
        });
    }

    @Override
    public void darDeBaja(Integer idFuncionario, UsuarioAutenticado admin) {
        Integer idSeguridad = lectura.execute(s -> funcionarios.findById(idFuncionario)
                .orElseThrow(() -> new RecursoNoEncontradoException("Funcionario inexistente."))
                .getUsuario().getIdUsuarioSeguridad());
        // Primero identidad (corta el acceso), luego la designacion.
        identidad.cambiarEstado(idSeguridad, false);
        escritura.executeWithoutResult(s -> {
            auditoria.marcarNegocio(admin.usuario());
            Funcionario f = funcionarios.findById(idFuncionario).orElseThrow();
            f.setEstado("I");
            funcionarios.save(f);
        });
    }
}
