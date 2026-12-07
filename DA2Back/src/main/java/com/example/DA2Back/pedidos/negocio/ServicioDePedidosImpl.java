package com.example.DA2Back.pedidos.negocio;

import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.dato.Rol;
import com.example.DA2Back.Seguridad.dato.EstadoUsuario;
import com.example.DA2Back.deposito.dato.DepositoRepository;
import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.pedidos.dato.EstadoPedido;
import com.example.DA2Back.pedidos.dato.EstadoHistoricoPedido;
import com.example.DA2Back.pedidos.dato.HistorialEstadoPedido;
import com.example.DA2Back.pedidos.dato.HistorialEstadoPedidoRepository;
import com.example.DA2Back.inventario.dato.Inventario;
import com.example.DA2Back.inventario.dato.ItemInventario;
import com.example.DA2Back.inventario.dato.ItemInventarioRepository;
import com.example.DA2Back.inventario.negocio.IInventario;
import com.example.DA2Back.pedidos.dato.DetallePedido;
import com.example.DA2Back.pedidos.dto.DetallePedidoResponseDTO;
import com.example.DA2Back.producto.dato.Producto;
import com.example.DA2Back.producto.dato.ProductoRepository;
import com.example.DA2Back.pedidos.dto.DetallePedidoDTO;
import com.example.DA2Back.pedidos.dato.Pedido;
import com.example.DA2Back.pedidos.dato.PedidosRepository;
import com.example.DA2Back.pedidos.dato.TipoEnvio;
import com.example.DA2Back.pedidos.dto.CrearPedidoDTO;
import com.example.DA2Back.pedidos.dto.HistorialEstadoDTO;
import com.example.DA2Back.pedidos.dto.PedidoResponseDTO;
import com.example.DA2Back.pedidos.negocio.state.ResolverEstadoPedido;
import com.example.DA2Back.repartidor.dato.EstadoRepartidor;
import com.example.DA2Back.repartidor.dato.Repartidor;
import com.example.DA2Back.repartidor.dato.RepartidorRepository;
import com.example.DA2Back.notificacion.negocio.NotificacionService;
import com.example.DA2Back.cotizacion.dto.CotizacionDTO;
import com.example.DA2Back.cotizacion.negocio.ServicioDeCotizacion;
import com.example.DA2Back.pedidos.negocio.evento.PedidoListoParaRetirarEvent;
import com.example.DA2Back.pedidos.excepcion.PrecondicionFallidaException;
import com.example.DA2Back.transportista.negocio.ServicioDeTransportistas;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

/**
 * Servicio de dominio para el ciclo de vida de los Pedidos.
 *
 * Es la ÚNICA puerta de entrada para mutar un Pedido. Utiliza el
 * patrón State (ResolverEstadoPedido) para que cada estado del pedido
 * defina qué transiciones son válidas, eliminando if/switch en este
 * servicio y garantizando consistencia con el módulo de Repartidores.
 */
@Service
@RequiredArgsConstructor
public class ServicioDePedidosImpl implements ServicioDePedidos {

    private static final List<EstadoPedido> ESTADOS_ACTIVOS =
            List.of(EstadoPedido.ASIGNADO, EstadoPedido.RETIRADO, EstadoPedido.EN_CAMINO);

        private final PedidosRepository pedidosRepository;
    private final RepartidorRepository repartidorRepository;
    private final UsuarioRepository usuarioRepository;
    private final HistorialEstadoPedidoRepository historialRepository;
    private final ResolverEstadoPedido resolverEstado;
    private final IInventario inventarioService;
    private final ItemInventarioRepository itemInventarioRepository;
    private final ProductoRepository productoRepository;
    private final DepositoRepository depositoRepository;
    private final AccesoPedidos accesoPedidos;
    private final NotificacionService notificacionService;
    private final ApplicationEventPublisher eventPublisher;
    private final ServicioDeCotizacion cotizacionService;
    private final ServicioDeTransportistas transportistaService;

    // -------------------------------------------------------------------------
    // Creación
    // -------------------------------------------------------------------------

    @Override
    @Transactional
    public PedidoResponseDTO crearPedido(CrearPedidoDTO dto, Usuario usuario) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO);
        if (dto == null) throw new IllegalArgumentException("El pedido es obligatorio");
        Long comercioId = alcance.comercioId() != null ? alcance.comercioId() : dto.getComercioId();
        if (dto.getComercioId() != null) alcance.validarComercio(dto.getComercioId());
        validarDepositoDelComercio(comercioId, dto.getDepositoId());

        // Resolver y validar todos los items antes de descontar una sola unidad.
        Map<Long, Integer> cantidades = new LinkedHashMap<>();
        if (dto.getDetalles() != null) {
            for (DetallePedidoDTO d : dto.getDetalles()) {
                if (d == null || d.getProductoId() == null || d.getCantidad() == null || d.getCantidad() <= 0) {
                    throw new IllegalArgumentException("Cada detalle requiere producto y cantidad positiva");
                }
                long total = (long) cantidades.getOrDefault(d.getProductoId(), 0) + d.getCantidad();
                if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("Cantidad fuera de rango");
                cantidades.put(d.getProductoId(), (int) total);
            }
        }
        Map<Long, ItemInventario> items = new LinkedHashMap<>();
        if (!cantidades.isEmpty()) {
            Inventario inv = inventarioService.obtenerPorComercio(comercioId);
            validarComercioRelacionado(comercioId, inv.getComercio() == null ? null : inv.getComercio().getId());
            // Orden estable de bloqueos para pedidos con varios productos.
            for (var entrada : cantidades.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                Producto prod = productoRepository.findById(entrada.getKey())
                        .orElseThrow(() -> new NoSuchElementException("Producto no encontrado"));
                validarComercioRelacionado(comercioId, prod.getComercio() == null ? null : prod.getComercio().getId());
                ItemInventario item = itemInventarioRepository
                        .buscarParaActualizarStock(inv.getId(), prod.getId(), dto.getDepositoId())
                        .orElseThrow(() -> new IllegalStateException("Producto sin stock en el deposito seleccionado"));
                validarItemDelComercio(item, comercioId);
                if (item.getCantidad() == null || item.getCantidad() < entrada.getValue()) {
                    throw new IllegalStateException("Stock insuficiente para el producto: " + prod.getNombre());
                }
                items.put(prod.getId(), item);
            }
        }
        // Cotizacion del envio (distancia + cantidad de objetos). Se calcula antes de tocar el stock.
        int cantidadObjetos = cantidades.values().stream().mapToInt(Integer::intValue).sum();
        TipoEnvio tipoEnvio = dto.getTipoEnvio() == null ? TipoEnvio.LOGIRED : dto.getTipoEnvio();
        CotizacionDTO cotizacion = cotizacionService.cotizar(
                dto.getDepositoId(), dto.getDireccionOrigen(), dto.getDireccionDestino(), cantidadObjetos, tipoEnvio);

        Pedido pedido = Pedido.builder()
                .comercioId(comercioId)
                .depositoId(dto.getDepositoId())
                // Si no se informo direccion, la cotizacion ya resolvio el valor por defecto
                // (deposito para el origen, comercio para el destino).
                .direccionDestino(cotizacion.destino().direccion())
                .direccionOrigen(cotizacion.origen().direccion())
                .origenLat(cotizacion.origen().lat())
                .origenLng(cotizacion.origen().lng())
                .destinoLat(cotizacion.destino().lat())
                .destinoLng(cotizacion.destino().lng())
                .distanciaKm(cotizacion.distanciaKm())
                .duracionEstimadaMin(cotizacion.duracionEstimadaMin())
                .cantidadObjetos(cotizacion.cantidadObjetos())
                .costoEnvio(cotizacion.costoTotal())
                .cotizacionEstimada(cotizacion.estimada())
                .fechaCreacion(LocalDateTime.now())
                .estado(EstadoPedido.CREADO)
                .tipoEnvio(tipoEnvio)
                .build();

        if (dto.getDetalles() != null && !dto.getDetalles().isEmpty()) {
            for (DetallePedidoDTO d : dto.getDetalles()) {
                ItemInventario item = items.get(d.getProductoId());
                Producto prod = item.getProducto();
                int cantidadDisponibleAntes = item.getCantidad();
                item.setCantidad(item.getCantidad() - d.getCantidad());
                itemInventarioRepository.save(item);
                notificacionService.notificarSiCruzoStockMinimo(
                        item, cantidadDisponibleAntes, item.getCantidad());

                DetallePedido detalle = DetallePedido.builder()
                        .pedido(pedido)
                        .producto(prod)
                        .cantidad(d.getCantidad())
                        .build();
                pedido.getDetalles().add(detalle);
            }
        }

        Pedido guardado = pedidosRepository.save(pedido);
        if (guardado.getTipoEnvio() == TipoEnvio.EXTERNO) {
            transportistaService.asignarParaPedido(guardado); // si falla: rollback de pedido y stock
        }
        registrarHistorial(guardado, EstadoPedido.CREADO);
        return toResponseDTO(guardado);
    }

    /**
     * Cotiza un envio sin crear el pedido ni descontar stock. Aplica los mismos
     * controles de alcance que crearPedido.
     */
    @Override
    @Transactional(readOnly = true)
    public CotizacionDTO cotizarPedido(CrearPedidoDTO dto, Usuario usuario) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO);
        if (dto == null) throw new IllegalArgumentException("El pedido es obligatorio");
        Long comercioId = alcance.comercioId() != null ? alcance.comercioId() : dto.getComercioId();
        if (dto.getComercioId() != null) alcance.validarComercio(dto.getComercioId());
        validarDepositoDelComercio(comercioId, dto.getDepositoId());

        long objetos = 0;
        if (dto.getDetalles() != null) {
            for (DetallePedidoDTO d : dto.getDetalles()) {
                if (d == null || d.getCantidad() == null || d.getCantidad() <= 0) {
                    throw new IllegalArgumentException("Cada detalle requiere cantidad positiva");
                }
                objetos += d.getCantidad();
            }
        }
        if (objetos > Integer.MAX_VALUE) throw new IllegalArgumentException("Cantidad fuera de rango");
        TipoEnvio tipoEnvio = dto.getTipoEnvio() == null ? TipoEnvio.LOGIRED : dto.getTipoEnvio();
        return cotizacionService.cotizar(
                dto.getDepositoId(), dto.getDireccionOrigen(), dto.getDireccionDestino(), (int) objetos, tipoEnvio);
    }

    // -------------------------------------------------------------------------
    // Consultas
    // -------------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public PedidoResponseDTO obtenerPorId(Long id, Usuario usuario) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO, Rol.DEPOSITO);
        Pedido pedido = buscarPedido(id);
        alcance.validarPedido(pedido);
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PedidoResponseDTO> listarTodos(Usuario usuario) {
        return consultarEnAlcance(usuario, null, null, false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PedidoResponseDTO> listarPorComercio(Long comercioId, Usuario usuario) {
        return consultarEnAlcance(usuario, comercioId, null, false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PedidoResponseDTO> listarPorEstado(EstadoPedido estado, Usuario usuario) {
        return consultarEnAlcance(usuario, null, estado, false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PedidoResponseDTO> listarPendientesAsignables(Usuario usuario) {
        return consultarEnAlcance(usuario, null, EstadoPedido.LISTO_PARA_RETIRAR, true);
    }

    private List<PedidoResponseDTO> consultarEnAlcance(Usuario usuario, Long comercioId,
                                                     EstadoPedido estado, boolean sinRepartidor) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO, Rol.DEPOSITO);
        if (comercioId != null) alcance.validarComercio(comercioId);
        return pedidosRepository.buscarEnAlcance(
                alcance.comercioId() != null ? alcance.comercioId() : comercioId,
                alcance.depositoId(), estado, sinRepartidor).stream()
                .map(this::toResponseDTO)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<PedidoResponseDTO> listarPendientesAsignables() {
        return pedidosRepository.findByEstadoAndRepartidorIsNull(EstadoPedido.LISTO_PARA_RETIRAR).stream()
                .map(this::toResponseDTO)
                .collect(Collectors.toList());
    }

    // -------------------------------------------------------------------------
    // Transiciones de estado (via patrón State)
    // -------------------------------------------------------------------------

    /**
     * Marca listo para retirar un pedido propio: CREADO -> LISTO_PARA_RETIRAR.
     * La asignacion posterior se centraliza en asignarRepartidor.
     */
    @Override
    @Transactional
    public PedidoResponseDTO marcarListoParaRetirar(Long id, Usuario usuario) {
        return marcarListoParaRetirar(id, usuario, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO marcarListoParaRetirar(Long id, Usuario usuario, String ifMatch) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO, Rol.DEPOSITO);
        Pedido pedido = buscarPedidoParaTransicion(id);
        alcance.validarPedido(pedido);
        verificarPrecondicion(pedido, ifMatch);
        validarDepositoDelComercio(pedido.getComercioId(), pedido.getDepositoId());
        if (pedido.getTipoEnvio() == TipoEnvio.EXTERNO) {
            throw new IllegalStateException(
                    "Los envíos externos deben marcarse CON_TRANSPORTISTA antes de enviarse");
        }
        resolverEstado.resolver(pedido.getEstado()).marcarListoParaRetirar(pedido);
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.LISTO_PARA_RETIRAR);
        // Dispara el proceso asincronico: tras el commit se publica en la cola de ActiveMQ
        // y un consumidor asigna automaticamente un repartidor disponible.
        if (pedido.getTipoEnvio() != TipoEnvio.EXTERNO) {
            eventPublisher.publishEvent(new PedidoListoParaRetirarEvent(pedido.getId()));
        }
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional
    public PedidoResponseDTO marcarConTransportista(Long id, Usuario usuario) {
        return marcarConTransportista(id, usuario, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO marcarConTransportista(Long id, Usuario usuario, String ifMatch) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO);
        Pedido pedido = buscarPedidoParaTransicion(id);
        alcance.validarPedido(pedido);
        verificarPrecondicion(pedido, ifMatch);
        if (pedido.getTipoEnvio() != TipoEnvio.EXTERNO) {
            throw new IllegalStateException("La transición CON_TRANSPORTISTA solo aplica a envíos externos");
        }
        if (pedido.getTransportista() == null || pedido.getCodigoEnvio() == null
                || pedido.getCodigoSeguimiento() == null) {
            throw new IllegalStateException("El envío externo no tiene transportista ni códigos asignados");
        }
        resolverEstado.resolver(pedido.getEstado()).marcarConTransportista(pedido);
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.CON_TRANSPORTISTA);
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional
    public PedidoResponseDTO marcarEnviado(Long id, Usuario usuario) {
        return marcarEnviado(id, usuario, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO marcarEnviado(Long id, Usuario usuario, String ifMatch) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO);
        Pedido pedido = buscarPedidoParaTransicion(id);
        alcance.validarPedido(pedido);
        verificarPrecondicion(pedido, ifMatch);
        if (pedido.getTipoEnvio() != TipoEnvio.EXTERNO) {
            throw new IllegalStateException("La transición enviado solo aplica a envíos externos");
        }
        resolverEstado.resolver(pedido.getEstado()).marcarEnviado(pedido);
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.ENTREGADO);
        if (transportistaService != null) {
            transportistaService.liberarSiCorresponde(pedido);
        }
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional
    public PedidoResponseDTO asignarRepartidor(Long pedidoId, Long repartidorId) {
        return asignarRepartidor(pedidoId, repartidorId, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO asignarRepartidor(Long pedidoId, Long repartidorId, String ifMatch) {
        Pedido pedido = buscarPedidoParaAsignar(pedidoId);
        verificarPrecondicion(pedido, ifMatch);
        Repartidor repartidor = repartidorRepository.findByIdForUpdate(repartidorId)
                .orElseThrow(() -> new NoSuchElementException(
                        "Repartidor con id=" + repartidorId + " no encontrado"));

        if (pedido.getRepartidor() != null) {
            throw new IllegalStateException("El pedido ya tiene un repartidor asignado");
        }

        var usuarioRepartidor = usuarioRepository.findById(repartidor.getUsuarioId())
                .orElseThrow(() -> new IllegalStateException("El usuario repartidor no existe"));
        if (usuarioRepartidor.getRol() != Rol.REPARTIDOR
                || usuarioRepartidor.getEstado() != EstadoUsuario.VALIDADO) {
            throw new IllegalStateException("El usuario repartidor debe estar VALIDADO para recibir pedidos");
        }

        if (!repartidor.isActivo()) {
            throw new IllegalStateException("No se puede asignar el pedido a un repartidor inactivo");
        }

        if (repartidor.getEstado() != EstadoRepartidor.DISPONIBLE) {
            throw new IllegalStateException(
                    "El repartidor debe estar DISPONIBLE para tomar o recibir un pedido");
        }

        if (pedidosRepository.existsByRepartidorIdAndEstadoIn(repartidor.getId(), ESTADOS_ACTIVOS)) {
            throw new IllegalStateException("El repartidor ya tiene un pedido activo");
        }

        // El estado actual del pedido valida si la transición es legal
        resolverEstado.resolver(pedido.getEstado()).asignarRepartidor(pedido, repartidor);
        repartidor.setEstado(EstadoRepartidor.EN_ENTREGA);

        pedidosRepository.save(pedido);
        repartidorRepository.save(repartidor);
        registrarHistorial(pedido, EstadoPedido.ASIGNADO);
        if (notificacionService != null) {
            notificacionService.notificarPedidoAsignado(pedido, repartidor);
        }
        return toResponseDTO(pedido);
    }

    /**
     * Confirma el retiro: ASIGNADO -> RETIRADO.
     */
    @Override
    @Transactional
    public PedidoResponseDTO marcarRetirado(Long id) {
        return marcarRetirado(id, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO marcarRetirado(Long id, String ifMatch) {
        Pedido pedido = buscarPedidoParaTransicion(id);
        verificarPrecondicion(pedido, ifMatch);
        validarRepartidorAsignadoOperativo(pedido, null);
        resolverEstado.resolver(pedido.getEstado()).marcarRetirado(pedido);
        pedido.getRepartidor().setEstado(EstadoRepartidor.EN_ENTREGA);
        repartidorRepository.save(pedido.getRepartidor());
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.RETIRADO);
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional
    public PedidoResponseDTO marcarRetiradoPorRepartidor(Long id, Long repartidorId) {
        Pedido pedido = buscarPedidoParaTransicion(id);
        validarRepartidorAsignadoOperativo(pedido, repartidorId);
        resolverEstado.resolver(pedido.getEstado()).marcarRetirado(pedido);
        pedido.getRepartidor().setEstado(EstadoRepartidor.EN_ENTREGA);
        repartidorRepository.save(pedido.getRepartidor());
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.RETIRADO);
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional
    public PedidoResponseDTO iniciarViaje(Long id) {
        return iniciarViaje(id, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO iniciarViaje(Long id, String ifMatch) {
        Pedido pedido = buscarPedidoParaTransicion(id);
        verificarPrecondicion(pedido, ifMatch);
        validarRepartidorAsignadoOperativo(pedido, null);
        resolverEstado.resolver(pedido.getEstado()).iniciarViaje(pedido);
        pedido.getRepartidor().setEstado(EstadoRepartidor.EN_ENTREGA);
        repartidorRepository.save(pedido.getRepartidor());
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.EN_CAMINO);
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional
    public PedidoResponseDTO iniciarViajePorRepartidor(Long id, Long repartidorId) {
        Pedido pedido = buscarPedidoParaTransicion(id);
        validarRepartidorAsignadoOperativo(pedido, repartidorId);
        resolverEstado.resolver(pedido.getEstado()).iniciarViaje(pedido);
        pedido.getRepartidor().setEstado(EstadoRepartidor.EN_ENTREGA);
        repartidorRepository.save(pedido.getRepartidor());
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.EN_CAMINO);
        return toResponseDTO(pedido);
    }

    /**
     * El repartidor confirma la entrega: EN_CAMINO → ENTREGADO.
     * Libera al repartidor si no tiene otros pedidos activos.
     */
    @Override
    @Transactional
    public PedidoResponseDTO entregar(Long id) {
        return entregar(id, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO entregar(Long id, String ifMatch) {
        Pedido pedido = buscarPedidoParaTransicion(id);
        verificarPrecondicion(pedido, ifMatch);
        validarRepartidorAsignadoOperativo(pedido, null);
        resolverEstado.resolver(pedido.getEstado()).entregar(pedido);
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.ENTREGADO);
        liberarRepartidorSiCorresponde(pedido);
        return toResponseDTO(pedido);
    }

    @Override
    @Transactional
    public PedidoResponseDTO entregarPorRepartidor(Long id, Long repartidorId) {
        Pedido pedido = buscarPedidoParaTransicion(id);
        validarRepartidorAsignadoOperativo(pedido, repartidorId);
        resolverEstado.resolver(pedido.getEstado()).entregar(pedido);
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.ENTREGADO);
        liberarRepartidorSiCorresponde(pedido);
        return toResponseDTO(pedido);
    }

    /**
     * Cancela el pedido desde cualquier estado que lo permita.
     * Restaura el stock en el inventario del depósito y libera al repartidor si estaba asignado.
     */
    @Override
    @Transactional
    public PedidoResponseDTO cancelar(Long id, Usuario usuario) {
        return cancelar(id, usuario, null);
    }

    @Override
    @Transactional
    public PedidoResponseDTO cancelar(Long id, Usuario usuario, String ifMatch) {
        var alcance = accesoPedidos.resolver(usuario, Rol.ADMIN, Rol.COMERCIO);
        Pedido pedido = buscarPedidoParaTransicion(id);
        alcance.validarPedido(pedido);
        verificarPrecondicion(pedido, ifMatch);
        // Mismo orden que las otras transiciones: pedido, repartidor y luego stock.
        if (pedido.getRepartidor() != null) {
            pedido.setRepartidor(repartidorRepository.findByIdForUpdate(pedido.getRepartidor().getId())
                    .orElseThrow(() -> new IllegalStateException("Repartidor asignado inexistente")));
        }
        Map<Long, ItemInventario> stockParaRestaurar = validarEntidadesParaRestaurar(pedido);
        resolverEstado.resolver(pedido.getEstado()).cancelar(pedido);
        restaurarStock(pedido, stockParaRestaurar);
        pedidosRepository.save(pedido);
        registrarHistorial(pedido, EstadoPedido.CANCELADO);
        liberarRepartidorSiCorresponde(pedido);
        if (transportistaService != null) {
            transportistaService.liberarSiCorresponde(pedido);
        }
        return toResponseDTO(pedido);
    }

    // -------------------------------------------------------------------------
    // Helpers privados
    // -------------------------------------------------------------------------

    private Pedido buscarPedido(Long id) {
        return pedidosRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException(
                        "Pedido con id=" + id + " no encontrado"));
    }

    /**
     * Precondicion HTTP (If-Match). Se evalua con el pedido ya bloqueado (SELECT ... FOR UPDATE) y
     * antes de aplicar la transicion, de modo que no hay ventana entre el chequeo y la escritura:
     * si el ETag recibido no coincide con el estado actual se responde 412 y no se modifica nada.
     * Sin If-Match (null) el comportamiento es el de siempre.
     */
    private void verificarPrecondicion(Pedido pedido, String ifMatch) {
        if (ifMatch == null) {
            return;
        }
        if (!EtagPedido.coincide(ifMatch, EtagPedido.de(pedido))) {
            throw new PrecondicionFallidaException(
                    "El pedido cambió desde que lo consultaste: el ETag de If-Match no coincide con el estado actual");
        }
    }

    private Pedido buscarPedidoParaAsignar(Long id) {
        return pedidosRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NoSuchElementException(
                        "Pedido con id=" + id + " no encontrado"));
    }

    private Pedido buscarPedidoParaTransicion(Long id) {
        return pedidosRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NoSuchElementException(
                        "Pedido con id=" + id + " no encontrado"));
    }

    private Repartidor validarRepartidorAsignadoOperativo(Pedido pedido, Long repartidorEsperadoId) {
        if (pedido.getRepartidor() == null || pedido.getRepartidor().getId() == null) {
            throw new IllegalStateException("El pedido no tiene un repartidor asignado");
        }

        Repartidor repartidor = repartidorRepository.findByIdForUpdate(pedido.getRepartidor().getId())
                .orElseThrow(() -> new NoSuchElementException(
                        "Repartidor con id=" + pedido.getRepartidor().getId() + " no encontrado"));

        if (repartidorEsperadoId != null && !repartidor.getId().equals(repartidorEsperadoId)) {
            throw new AccessDeniedException("El pedido no pertenece al repartidor autenticado");
        }

        if (!repartidor.isActivo()) {
            throw new IllegalStateException("El repartidor asignado está inactivo");
        }

        if (repartidor.getEstado() != EstadoRepartidor.EN_ENTREGA) {
            throw new IllegalStateException(
                    "El repartidor debe estar EN_ENTREGA para operar el pedido");
        }

        pedido.setRepartidor(repartidor);
        return repartidor;
    }

    private void registrarHistorial(Pedido pedido, EstadoPedido estado) {
        HistorialEstadoPedido historial = HistorialEstadoPedido.builder()
                .pedido(pedido)
                .estado(EstadoHistoricoPedido.desdeOperativo(estado))
                .fechaHora(LocalDateTime.now())
                .build();
        historialRepository.save(historial);
        if (estado != EstadoPedido.CREADO && notificacionService != null) {
            notificacionService.notificarActualizacionPedido(pedido, estado);
        }
    }

    /**
     * Si el pedido terminó (ENTREGADO o CANCELADO) y el repartidor
     * no tiene otros pedidos activos, lo devuelve al estado DISPONIBLE.
     */
    private void liberarRepartidorSiCorresponde(Pedido pedido) {
        if (pedido.getRepartidor() == null) return;

        Repartidor repartidor = pedido.getRepartidor();
        boolean tieneOtroActivo = pedidosRepository
                .existsByRepartidorIdAndEstadoIn(repartidor.getId(), ESTADOS_ACTIVOS);

        if (!tieneOtroActivo && repartidor.isActivo()) {
            repartidor.setEstado(EstadoRepartidor.DISPONIBLE);
            repartidorRepository.save(repartidor);
        }
    }

        private PedidoResponseDTO toResponseDTO(Pedido pedido) {
        Long repartidorId = pedido.getRepartidor() != null ? pedido.getRepartidor().getId() : null;
        String repartidorNombre = null;
        if (pedido.getRepartidor() != null && pedido.getRepartidor().getUsuarioId() != null) {
            Usuario usuario = buscarUsuario(pedido.getRepartidor().getUsuarioId());
            if (usuario != null) {
                repartidorNombre = usuario.getNombre() + " " + usuario.getApellido();
            }
        }

        List<HistorialEstadoDTO> historialDTO = pedido.getHistorial() != null
                ? pedido.getHistorial().stream()
                    .sorted(Comparator.comparing(HistorialEstadoPedido::getFechaHora).reversed())
                    .map(h -> HistorialEstadoDTO.builder()
                        .id(h.getId())
                        .estado(h.getEstado())
                        .fechaHora(h.getFechaHora())
                        .build())
                    .collect(Collectors.toList())
                : new ArrayList<>();

        List<DetallePedidoResponseDTO> detallesDTO = pedido.getDetalles() != null
                ? pedido.getDetalles().stream()
                    .map(d -> DetallePedidoResponseDTO.builder()
                        .id(d.getId())
                        .productoId(d.getProducto().getId())
                        .productoNombre(d.getProducto().getNombre())
                        .cantidad(d.getCantidad())
                        .build())
                    .collect(Collectors.toList())
                : new ArrayList<>();

        return PedidoResponseDTO.builder()
                .id(pedido.getId())
                .comercioId(pedido.getComercioId())
                .depositoId(pedido.getDepositoId())
                .direccionDestino(pedido.getDireccionDestino())
                .direccionOrigen(pedido.getDireccionOrigen())
                .fechaCreacion(pedido.getFechaCreacion())
                .estado(pedido.getEstado())
                .repartidorId(repartidorId)
                .repartidorNombre(repartidorNombre)
                .historial(historialDTO)
                .detalles(detallesDTO)
                .cantidadObjetos(pedido.getCantidadObjetos())
                .distanciaKm(pedido.getDistanciaKm())
                .duracionEstimadaMin(pedido.getDuracionEstimadaMin())
                .costoEnvio(pedido.getCostoEnvio())
                .cotizacionEstimada(pedido.getCotizacionEstimada())
                .tipoEnvio(pedido.getTipoEnvio() == null ? TipoEnvio.LOGIRED : pedido.getTipoEnvio())
                .transportistaId(pedido.getTransportista() == null ? null : pedido.getTransportista().getId())
                .transportistaEmpresa(pedido.getTransportista() == null ? null : pedido.getTransportista().getEmpresa())
                .codigoEnvio(pedido.getCodigoEnvio())
                .codigoSeguimiento(pedido.getCodigoSeguimiento())
                .build();
    }

    private void restaurarStock(Pedido pedido, Map<Long, ItemInventario> stockParaRestaurar) {
        if (pedido.getDetalles() == null) return;
        for (DetallePedido detalle : pedido.getDetalles()) {
            ItemInventario item = stockParaRestaurar.get(detalle.getProducto().getId());
            long cantidad = (long) item.getCantidad() + detalle.getCantidad();
            if (cantidad > Integer.MAX_VALUE) throw new IllegalStateException("Cantidad de stock fuera de rango");
            item.setCantidad((int) cantidad);
            itemInventarioRepository.save(item);
        }
    }

    private Usuario buscarUsuario(Long usuarioId) {
        if (usuarioId == null) return null;
        return usuarioRepository.findById(usuarioId).orElse(null);
    }

    private void validarDepositoDelComercio(Long comercioId, Long depositoId) {
        if (comercioId == null || depositoId == null) {
            throw new IllegalArgumentException("Comercio y deposito son obligatorios");
        }
        var deposito = depositoRepository.findById(depositoId)
                .orElseThrow(() -> new NoSuchElementException("Deposito no encontrado"));
        validarComercioRelacionado(comercioId, deposito.getComercio() == null ? null : deposito.getComercio().getId());
    }

    private void validarComercioRelacionado(Long esperado, Long real) {
        if (esperado == null || !esperado.equals(real)) {
            throw new AccessDeniedException("Las entidades no pertenecen al comercio autorizado");
        }
    }

    private void validarItemDelComercio(ItemInventario item, Long comercioId) {
        validarComercioRelacionado(comercioId, item.getInventario().getComercio() == null
                ? null : item.getInventario().getComercio().getId());
        validarComercioRelacionado(comercioId, item.getProducto().getComercio() == null
                ? null : item.getProducto().getComercio().getId());
        validarComercioRelacionado(comercioId, item.getDeposito().getComercio() == null
                ? null : item.getDeposito().getComercio().getId());
    }

    private Map<Long, ItemInventario> validarEntidadesParaRestaurar(Pedido pedido) {
        validarDepositoDelComercio(pedido.getComercioId(), pedido.getDepositoId());
        Map<Long, ItemInventario> stock = new LinkedHashMap<>();
        if (pedido.getDetalles() == null || pedido.getDetalles().isEmpty()) return stock;
        Inventario inv = inventarioService.obtenerPorComercio(pedido.getComercioId());
        validarComercioRelacionado(pedido.getComercioId(), inv.getComercio() == null ? null : inv.getComercio().getId());
        for (DetallePedido detalle : pedido.getDetalles()) {
            if (detalle == null || detalle.getProducto() == null || detalle.getCantidad() == null || detalle.getCantidad() <= 0) {
                throw new IllegalStateException("El pedido tiene detalles incompletos; no se puede restituir stock");
            }
        }
        for (DetallePedido detalle : pedido.getDetalles().stream()
                .sorted(Comparator.comparing(d -> d.getProducto().getId())).toList()) {
            validarComercioRelacionado(pedido.getComercioId(), detalle.getProducto().getComercio() == null
                    ? null : detalle.getProducto().getComercio().getId());
            ItemInventario item = itemInventarioRepository.buscarParaActualizarStock(
                    inv.getId(), detalle.getProducto().getId(), pedido.getDepositoId())
                    .orElseThrow(() -> new IllegalStateException("No existe el item necesario para restituir stock"));
            validarItemDelComercio(item, pedido.getComercioId());
            if (item.getCantidad() == null || item.getCantidad() < 0) throw new IllegalStateException("Stock inconsistente");
            stock.put(detalle.getProducto().getId(), item);
        }
        return stock;
    }
}
