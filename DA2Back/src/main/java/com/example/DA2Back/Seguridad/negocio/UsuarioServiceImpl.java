package com.example.DA2Back.Seguridad.negocio;

import java.util.List;
import java.util.function.BiConsumer;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.example.DA2Back.deposito.negocio.IDeposito;
import com.example.DA2Back.deposito.dto.AsociarDepositoDTO;
import com.example.DA2Back.deposito.dto.DepositoCreateDTO;
import com.example.DA2Back.deposito.dto.DepositoResponseDTO;
import com.example.DA2Back.comercio.comercioDTOs.ComercioResponseDTO;
import com.example.DA2Back.comercio.negocio.IComercio;

import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.dato.EstadoUsuario;
import com.example.DA2Back.Seguridad.dato.Rol;
import com.example.DA2Back.Seguridad.dato.TemaInterfaz;
import com.example.DA2Back.repartidor.negocio.IRepartidorService;
import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.Seguridad.dto.ActualizarUsuarioAdminDTO;
import com.example.DA2Back.Seguridad.dto.ActualizarMiPerfilDTO;
import com.example.DA2Back.Seguridad.dto.CambiarPasswordAdminDTO;
import com.example.DA2Back.Seguridad.dto.CambiarMiPasswordDTO;
import com.example.DA2Back.Seguridad.validacion.PoliticaPasswordNueva;
import com.example.DA2Back.Seguridad.excepcion.CambioPasswordInvalidoException;
import com.example.DA2Back.Seguridad.dto.RegisterDTO;
import com.example.DA2Back.Seguridad.dto.RegistroDepositoDTO;
import com.example.DA2Back.Seguridad.dto.UsuarioResponseDTO;
import com.example.DA2Back.Seguridad.dto.perfilAdmin.ActualizarPerfilAdminDTO;
import com.example.DA2Back.Seguridad.dto.perfilAdmin.PerfilAdminDTO;
import com.example.DA2Back.Seguridad.dto.perfilAdmin.UsuarioAdminDetalleDTO;
import com.example.DA2Back.notificacion.negocio.NotificacionService;
import com.example.DA2Back.Seguridad.excepcion.RecursoNoEncontradoException;
import com.example.DA2Back.Seguridad.excepcion.UsuarioYaExisteException;
import com.example.DA2Back.Seguridad.negocio.State.ResolverEstadoUsuario;
import com.example.DA2Back.Seguridad.negocio.StrategyPerfilAdmin.IPerfilAdmin;
import com.example.DA2Back.Seguridad.negocio.StrategyPerfilAdmin.ResolverPerfilAdmin;
import com.example.DA2Back.Seguridad.negocio.State.IEstadoUsuario;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class UsuarioServiceImpl implements IUsuarioService {

    private final UsuarioRepository usuarioRepository;
    private final UsuarioFactory usuarioFactory;
    private final ResolverEstadoUsuario resolverEstadoUsuario;
    private final ResolverPerfilAdmin resolverPerfilAdmin;
    private final IDeposito depositoService;
    private final IComercio comercioService;
    private final PasswordEncoder passwordEncoder;
    private final NotificacionService notificacionService;
    private final IRepartidorService repartidorService;
    private final BloqueoCredencialesService bloqueoCredenciales;
    private final RefreshTokenService refreshTokens;
    private final LimiteCambioPassword limiteCambioPassword;

    @Override
    @Transactional
    public UsuarioResponseDTO registrar(RegisterDTO dto) {
        if (usuarioRepository.existsByEmail(dto.getEmail())) {
            throw new UsuarioYaExisteException("Ya existe un usuario con ese email");
        }

        Usuario usuario = usuarioFactory.crearDesdeRegistro(dto);
        Usuario guardado = usuarioRepository.save(usuario);

        usuarioFactory.crearEntidadRelacionada(dto, guardado.getId());
        notificacionService.notificarSolicitudRegistro(guardado);

        return UsuarioMapper.toResponseDTO(guardado);
    }

    @Override
    @Transactional
    public DepositoResponseDTO registrarDepositoParaComercio(RegistroDepositoDTO dto, Long usuarioComercioId) {
        // El comercio se resuelve desde el usuario autenticado, nunca desde el body:
        // así un comercio no puede vincular depósitos a otro.
        ComercioResponseDTO comercio = comercioService.obtenerPorUsuarioId(usuarioComercioId);

        // Se valida el tope antes de crear el usuario para fallar sin tocar la base.
        depositoService.validarCupoDisponible(comercio.getId());

        if (usuarioRepository.existsByEmail(dto.getEmail())) {
            throw new UsuarioYaExisteException("Ya existe un usuario con ese email");
        }

        if (usuarioRepository.existsPorDni(dto.getDni())) {
            throw new UsuarioYaExisteException("Ya existe un usuario con ese DNI");
        }

        Usuario usuarioDeposito = usuarioRepository.save(usuarioFactory.crearUsuarioDeposito(dto));

        DepositoCreateDTO depositoDTO = new DepositoCreateDTO();
        depositoDTO.setNombre(dto.getNombreDeposito());
        depositoDTO.setDireccion(dto.getDireccionDeposito());

        return depositoService.crear(depositoDTO, usuarioDeposito.getId(), comercio.getId());
    }

    @Override
    public List<UsuarioResponseDTO> listarTodos() {
        return usuarioRepository.findAll().stream()
                .map(UsuarioMapper::toResponseDTO)
                .toList();
    }

    @Override
    public UsuarioResponseDTO obtenerPorId(Long id) {
        Usuario usuario = usuarioRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no encontrado: " + id));
        return UsuarioMapper.toResponseDTO(usuario);
    }

    @Override
    public UsuarioResponseDTO obtenerPorEmail(String email) {
        Usuario usuario = usuarioRepository.findByEmail(email)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no encontrado: " + email));
        return UsuarioMapper.toResponseDTO(usuario);
    }

    @Override
    @Transactional
    public UsuarioResponseDTO actualizarMiPerfil(String email, ActualizarMiPerfilDTO dto) {
        if (dto.getNombre() == null && dto.getApellido() == null && dto.getTelefono() == null) {
            throw new IllegalArgumentException("Enviá al menos un dato personal para actualizar");
        }
        int actualizados = usuarioRepository.actualizarDatosPersonales(
                email, dto.getNombre(), dto.getApellido(), dto.getTelefono());
        if (actualizados != 1) {
            throw new RecursoNoEncontradoException("Usuario autenticado no encontrado");
        }
        return obtenerPorEmail(email);
    }

    @Override
    @Transactional
    public UsuarioResponseDTO actualizarUsuarioAdmin(Long id, ActualizarUsuarioAdminDTO dto) {
        Usuario usuario = bloqueoCredenciales.porId(id);

        boolean emailCambio = !usuario.getEmail().equalsIgnoreCase(dto.getEmail());
        if (emailCambio && usuarioRepository.existsByEmail(dto.getEmail())) {
            throw new UsuarioYaExisteException("Ya existe un usuario con ese email");
        }

        usuario.setNombre(dto.getNombre());
        usuario.setApellido(dto.getApellido());
        usuario.setTelefono(dto.getTelefono());
        usuario.setEmail(dto.getEmail());
        usuario.setDNI(dto.getDni());

        return UsuarioMapper.toResponseDTO(usuarioRepository.save(usuario));
    }

    @Override
    @Transactional
    public void resetearPasswordAdmin(Long id, CambiarPasswordAdminDTO dto) {
        PoliticaPasswordNueva.validar(dto.getPasswordNuevo());
        Usuario usuario = bloqueoCredenciales.porId(id);
        guardarPasswordYRevocar(usuario, dto.getPasswordNuevo());
    }

    @Override
    @Transactional
    public void cambiarMiPassword(String email, CambiarMiPasswordDTO dto) {
        // Proyeccion no bloqueante; identidad recibida exclusivamente del contexto autenticado.
        Long usuarioId = usuarioRepository.findIdByEmail(email)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario autenticado no encontrado"));
        limiteCambioPassword.registrar(usuarioId);
        Usuario usuario = bloqueoCredenciales.porId(usuarioId);
        if (!usuario.getEmail().equalsIgnoreCase(email)) {
            throw new com.example.DA2Back.Seguridad.excepcion.CredencialesModificadasException();
        }
        if (!usuario.isEnabled() || !usuario.isAccountNonLocked()) {
            throw new org.springframework.security.access.AccessDeniedException("La cuenta no está habilitada");
        }
        PoliticaPasswordNueva.validar(dto.getPasswordNuevo());
        if (!dto.getPasswordNuevo().equals(dto.getConfirmacionPassword())) {
            throw new CambioPasswordInvalidoException("PASSWORD_CONFIRMACION_DISTINTA", "La confirmación no coincide");
        }
        boolean coincide;
        try {
            coincide = dto.getPasswordActual() != null
                    && passwordEncoder.matches(dto.getPasswordActual(), usuario.getPassword());
        } catch (IllegalArgumentException ex) {
            coincide = false;
        }
        if (!coincide) {
            throw new CambioPasswordInvalidoException("PASSWORD_ACTUAL_INCORRECTA", "La contraseña actual es incorrecta");
        }
        if (passwordEncoder.matches(dto.getPasswordNuevo(), usuario.getPassword())) {
            throw new CambioPasswordInvalidoException("PASSWORD_SIN_CAMBIOS", "La contraseña nueva debe ser diferente de la actual");
        }
        guardarPasswordYRevocar(usuario, dto.getPasswordNuevo());
    }

    @Override
    @Transactional
    public void restablecerPassword(Long usuarioId, String passwordNueva) {
        PoliticaPasswordNueva.validar(passwordNueva);
        Usuario usuario = bloqueoCredenciales.porId(usuarioId);
        // La cuenta pudo bloquearse o desactivarse después de pedir el enlace.
        if (!usuario.isEnabled() || !usuario.isAccountNonLocked()) {
            throw CambioPasswordInvalidoException.enlaceInvalido();
        }
        guardarPasswordYRevocar(usuario, passwordNueva);
    }

    private void guardarPasswordYRevocar(Usuario usuario, String nueva) {
        usuario.setPassword(passwordEncoder.encode(nueva));
        // Flush dentro de la misma transaccion: revocarTodos refresca la entidad bajo lock.
        usuarioRepository.saveAndFlush(usuario);
        refreshTokens.revocarTodos(usuario.getId());
    }

    @Override
    @Transactional
    public UsuarioResponseDTO validar(Long id) {
        return aplicarTransicion(id, IEstadoUsuario::validar);
    }

    @Override
    @Transactional
    public UsuarioResponseDTO rechazar(Long id) {
        return aplicarTransicion(id, IEstadoUsuario::rechazar);
    }

    @Override
    @Transactional
    public UsuarioResponseDTO bloquear(Long id) {
        return aplicarTransicion(id, IEstadoUsuario::bloquear);
    }

    @Override
    @Transactional
    public UsuarioResponseDTO desbloquear(Long id) {
        return aplicarTransicion(id, IEstadoUsuario::desbloquear);
    }

    @Override
    @Transactional
    public void asociarDepositoAComercio(AsociarDepositoDTO dto) {
        depositoService.asociarAComercio(dto.getDepositoId(), dto.getComercioId());
    }

    public boolean existePorId(Long id) {
        return usuarioRepository.existsById(id);
    }

    private UsuarioResponseDTO aplicarTransicion(Long id, BiConsumer<IEstadoUsuario, Usuario> transicion) {
        Usuario usuario = bloqueoCredenciales.porId(id);

        EstadoUsuario estadoPrevio = usuario.getEstado();
        IEstadoUsuario estadoActual = resolverEstadoUsuario.resolver(estadoPrevio);
        transicion.accept(estadoActual, usuario);

        Usuario guardado = usuarioRepository.save(usuario);
        if (usuario.getRol() == Rol.REPARTIDOR
                && estadoPrevio == EstadoUsuario.EN_EVALUACION) {
            repartidorService.resolverEvaluacion(usuario.getId(),
                    usuario.getEstado() == EstadoUsuario.VALIDADO);
        }
        notificacionService.notificarActualizacionEstadoUsuario(guardado);
        return UsuarioMapper.toResponseDTO(guardado);
    }

    @Override
    public UsuarioAdminDetalleDTO obtenerDetalleAdmin(Long id) {
        return armarDetalleAdmin(buscarUsuario(id));
    }

    @Override
    @Transactional
    public UsuarioAdminDetalleDTO actualizarPerfilAdmin(Long id, ActualizarPerfilAdminDTO dto) {
        Usuario usuario = bloqueoCredenciales.porId(id);
 
        IPerfilAdmin perfil = resolverPerfilAdmin.resolver(usuario.getRol())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Los usuarios con rol " + usuario.getRol() + " no tienen datos de perfil editables"));
 
        perfil.actualizar(usuario, dto);
        usuarioRepository.save(usuario);
 
        return armarDetalleAdmin(usuario);
    }

    @Override
    @Transactional
    public UsuarioResponseDTO actualizarTema(String email, TemaInterfaz tema) {
        Usuario usuario = bloqueoCredenciales.porEmail(email);
        usuario.setTema(tema);
        return UsuarioMapper.toResponseDTO(usuarioRepository.save(usuario));
    }
 
    private UsuarioAdminDetalleDTO armarDetalleAdmin(Usuario usuario) {
        PerfilAdminDTO perfil = resolverPerfilAdmin.resolver(usuario.getRol())
                .flatMap(p -> p.obtener(usuario))
                .orElse(null);
 
        return UsuarioAdminDetalleDTO.builder()
                .usuario(UsuarioMapper.toResponseDTO(usuario))
                .perfil(perfil)
                .build();
    }
 
    private Usuario buscarUsuario(Long id) {
        return usuarioRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no encontrado: " + id));
    }
}
