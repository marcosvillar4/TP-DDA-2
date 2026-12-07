package com.example.DA2Back.pedidos.presentacion;

import com.example.DA2Back.pedidos.dato.EstadoPedido;
import com.example.DA2Back.Seguridad.dato.Usuario;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.example.DA2Back.cotizacion.dto.CotizacionDTO;
import com.example.DA2Back.idempotencia.negocio.ServicioIdempotencia;
import com.example.DA2Back.pedidos.dto.CrearPedidoDTO;
import com.example.DA2Back.pedidos.dto.DetallePedidoDTO;
import com.example.DA2Back.pedidos.dto.PedidoResponseDTO;
import com.example.DA2Back.pedidos.negocio.EtagPedido;
import com.example.DA2Back.pedidos.negocio.ServicioDePedidos;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.List;

/**
 * Controlador REST de la capa de Presentación para Pedidos.
 *
 * Expone consultas, cotizacion y transiciones. El servicio valida el alcance
 * del usuario y el patron State determina las transiciones permitidas.
 *
 * Semantica HTTP (Eje C):
 *  - Toda representacion de un pedido lleva la cabecera ETag.
 *  - Las transiciones aceptan If-Match: si el ETag esta desactualizado responden 412 sin modificar nada.
 *  - POST /api/pedidos acepta Idempotency-Key: un reintento con la misma clave devuelve el mismo
 *    pedido (Idempotent-Replayed: true) en lugar de crear otro.
 */
@RestController
@RequestMapping("/api/pedidos")
@RequiredArgsConstructor
public class PedidosRestController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private final ServicioDePedidos servicioDePedidos;
    private final ServicioIdempotencia servicioIdempotencia;

    /**
     * POST /api/pedidos — crea un nuevo pedido en estado CREADO.
     * Con la cabecera Idempotency-Key el reintento de una creacion ya hecha devuelve el mismo pedido.
     */
    @PostMapping
    public ResponseEntity<PedidoResponseDTO> crearPedido(@RequestBody CrearPedidoDTO dto,
                                                        @AuthenticationPrincipal Usuario usuario) {
        String clave = cabecera(IDEMPOTENCY_KEY);
        if (clave == null) {
            return creado(servicioDePedidos.crearPedido(dto, usuario), false);
        }
        ServicioIdempotencia.Resultado<PedidoResponseDTO> resultado = servicioIdempotencia.ejecutar(
                clave,
                usuario != null ? usuario.getId() : null,
                huella(dto),
                () -> servicioDePedidos.crearPedido(dto, usuario),
                pedido -> String.valueOf(pedido.getId()));
        // La primera ejecucion y sus repeticiones responden por el MISMO camino (lectura del pedido
        // persistido): asi el cuerpo es identico. El DTO que devuelve crearPedido se arma desde la
        // entidad en memoria y, por ejemplo, todavia no incluye el historial recien registrado.
        PedidoResponseDTO persistido =
                servicioDePedidos.obtenerPorId(Long.valueOf(resultado.referencia()), usuario);
        return creado(persistido, resultado.repetido());
    }

    /**
     * POST /api/pedidos/cotizar — cotiza el envio (distancia + cantidad de objetos)
     * sin crear el pedido. El front lo usa para mostrar el precio antes de confirmar.
     */
    @PostMapping("/cotizar")
    public ResponseEntity<CotizacionDTO> cotizarPedido(@RequestBody CrearPedidoDTO dto,
                                                      @AuthenticationPrincipal Usuario usuario) {
        return ResponseEntity.ok(servicioDePedidos.cotizarPedido(dto, usuario));
    }

    /** GET /api/pedidos — lista pedidos dentro del alcance del usuario autenticado. */
    @GetMapping
    public ResponseEntity<List<PedidoResponseDTO>> listarTodos(@AuthenticationPrincipal Usuario usuario) {
        return ResponseEntity.ok(servicioDePedidos.listarTodos(usuario));
    }

    /** GET /api/pedidos/{id} — obtiene un pedido por ID */
    @GetMapping("/{id}")
    public ResponseEntity<PedidoResponseDTO> obtenerPorId(@PathVariable Long id,
                                                        @AuthenticationPrincipal Usuario usuario) {
        return conEtag(servicioDePedidos.obtenerPorId(id, usuario));
    }

    /** GET /api/pedidos/comercio/{comercioId} — pedidos de un comercio */
    @GetMapping("/comercio/{comercioId}")
    public ResponseEntity<List<PedidoResponseDTO>> listarPorComercio(@PathVariable Long comercioId,
                                                                   @AuthenticationPrincipal Usuario usuario) {
        return ResponseEntity.ok(servicioDePedidos.listarPorComercio(comercioId, usuario));
    }

    /** GET /api/pedidos/estado/{estado} — pedidos por estado */
    @GetMapping("/estado/{estado}")
    public ResponseEntity<List<PedidoResponseDTO>> listarPorEstado(@PathVariable EstadoPedido estado,
                                                                 @AuthenticationPrincipal Usuario usuario) {
        return ResponseEntity.ok(servicioDePedidos.listarPorEstado(estado, usuario));
    }

    /** GET /api/pedidos/pendientes — pedidos LISTO_PARA_RETIRAR sin repartidor, dentro del alcance. */
    @GetMapping("/pendientes")
    public ResponseEntity<List<PedidoResponseDTO>> listarPendientesAsignables(@AuthenticationPrincipal Usuario usuario) {
        return ResponseEntity.ok(servicioDePedidos.listarPendientesAsignables(usuario));
    }

    /**
     * PATCH /api/pedidos/{id}/listo-para-retirar
     * CREADO -> LISTO_PARA_RETIRAR: ADMIN, COMERCIO o DEPOSITO dentro de su alcance.
     */
        @PatchMapping("/{id}/listo-para-retirar")
    public ResponseEntity<PedidoResponseDTO> marcarListoParaRetirar(@PathVariable Long id,
                                                                 @AuthenticationPrincipal Usuario usuario) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.marcarListoParaRetirar(id, usuario)
                : servicioDePedidos.marcarListoParaRetirar(id, usuario, ifMatch));
    }

    @PatchMapping("/{id}/con-transportista")
    public ResponseEntity<PedidoResponseDTO> marcarConTransportista(
            @PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.marcarConTransportista(id, usuario)
                : servicioDePedidos.marcarConTransportista(id, usuario, ifMatch));
    }

    @PatchMapping("/{id}/enviado")
    public ResponseEntity<PedidoResponseDTO> marcarEnviado(
            @PathVariable Long id, @AuthenticationPrincipal Usuario usuario) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.marcarEnviado(id, usuario)
                : servicioDePedidos.marcarEnviado(id, usuario, ifMatch));
    }

    /** LISTO_PARA_RETIRAR -> ASIGNADO: asignacion administrativa exclusiva de ADMIN. */
    @PatchMapping("/{id}/asignar/{repartidorId}")
    public ResponseEntity<PedidoResponseDTO> asignarRepartidor(
            @PathVariable Long id,
            @PathVariable Long repartidorId) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.asignarRepartidor(id, repartidorId)
                : servicioDePedidos.asignarRepartidor(id, repartidorId, ifMatch));
    }

    /**
     * PATCH /api/pedidos/{id}/retirar
     * ASIGNADO -> RETIRADO: operacion administrativa exclusiva de ADMIN.
     */
        @PatchMapping("/{id}/retirar")
    public ResponseEntity<PedidoResponseDTO> marcarRetirado(@PathVariable Long id) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.marcarRetirado(id)
                : servicioDePedidos.marcarRetirado(id, ifMatch));
    }

    /** RETIRADO -> EN_CAMINO: ADMIN; el repartidor utiliza su endpoint /repartidor/me. */
    @PatchMapping("/{id}/iniciar-viaje")
    public ResponseEntity<PedidoResponseDTO> iniciarViaje(@PathVariable Long id) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.iniciarViaje(id)
                : servicioDePedidos.iniciarViaje(id, ifMatch));
    }

    /**
     * PATCH /api/pedidos/{id}/entregar
     * EN_CAMINO -> ENTREGADO: ADMIN; el repartidor utiliza su endpoint /repartidor/me.
     */
    @PatchMapping("/{id}/entregar")
    public ResponseEntity<PedidoResponseDTO> entregar(@PathVariable Long id) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.entregar(id)
                : servicioDePedidos.entregar(id, ifMatch));
    }

    /**
     * DELETE /api/pedidos/{id}/cancelar
     * Cancela el pedido desde cualquier estado que lo permita.
     */
    @DeleteMapping("/{id}/cancelar")
    public ResponseEntity<PedidoResponseDTO> cancelar(@PathVariable Long id,
                                                     @AuthenticationPrincipal Usuario usuario) {
        String ifMatch = cabecera(HttpHeaders.IF_MATCH);
        return conEtag(ifMatch == null
                ? servicioDePedidos.cancelar(id, usuario)
                : servicioDePedidos.cancelar(id, usuario, ifMatch));
    }

    // -------------------------------------------------------------------------
    // Helpers HTTP
    // -------------------------------------------------------------------------

    /** 200 con la cabecera ETag calculada sobre la representacion devuelta. */
    private static ResponseEntity<PedidoResponseDTO> conEtag(PedidoResponseDTO dto) {
        if (dto == null) {
            return ResponseEntity.ok(dto);
        }
        return ResponseEntity.ok().eTag(EtagPedido.de(dto)).body(dto);
    }

    /** 201 con Location y ETag; en una repeticion idempotente agrega Idempotent-Replayed: true. */
    private static ResponseEntity<PedidoResponseDTO> creado(PedidoResponseDTO dto, boolean repetido) {
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.status(HttpStatus.CREATED);
        if (dto != null) {
            if (dto.getId() != null) {
                respuesta.location(URI.create("/api/pedidos/" + dto.getId()));
            }
            respuesta.eTag(EtagPedido.de(dto));
        }
        if (repetido) {
            respuesta.header(IDEMPOTENT_REPLAYED, "true");
        }
        return respuesta.body(dto);
    }

    /**
     * Valor de una cabecera del request en curso, o null si no vino (o si no hay request, como en
     * los tests unitarios del controlador). Asi las firmas de los endpoints no cambian.
     */
    private static String cabecera(String nombre) {
        RequestAttributes atributos = RequestContextHolder.getRequestAttributes();
        if (atributos instanceof ServletRequestAttributes servlet) {
            return servlet.getRequest().getHeader(nombre);
        }
        return null;
    }

    /** Representacion canonica del pedido solicitado, para detectar la reutilizacion de una clave con otro cuerpo. */
    private static String huella(CrearPedidoDTO dto) {
        StringBuilder canonico = new StringBuilder();
        if (dto == null) {
            canonico.append("null");
        } else {
            campo(canonico, dto.getComercioId());
            campo(canonico, dto.getDepositoId());
            campo(canonico, dto.getDireccionDestino());
            campo(canonico, dto.getDireccionOrigen());
            campo(canonico, dto.getTipoEnvio());
            if (dto.getDetalles() != null) {
                for (DetallePedidoDTO detalle : dto.getDetalles()) {
                    campo(canonico, detalle == null ? null : detalle.getProductoId());
                    campo(canonico, detalle == null ? null : detalle.getCantidad());
                }
            }
        }
        return ServicioIdempotencia.huella(canonico.toString());
    }

    /** Campo con prefijo de longitud: "a|b"+"c" y "a"+"b|c" no producen la misma huella. */
    private static void campo(StringBuilder canonico, Object valor) {
        String texto = String.valueOf(valor);
        canonico.append(texto.length()).append(':').append(texto).append(';');
    }
}
