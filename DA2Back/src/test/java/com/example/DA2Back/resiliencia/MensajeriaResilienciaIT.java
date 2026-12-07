package com.example.DA2Back.resiliencia;

import com.example.DA2Back.Seguridad.dato.EstadoUsuario;
import com.example.DA2Back.Seguridad.dato.Rol;
import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.comercio.dato.Comercio;
import com.example.DA2Back.comercio.dato.ComercioRepository;
import com.example.DA2Back.deposito.dato.Deposito;
import com.example.DA2Back.deposito.dato.DepositoRepository;
import com.example.DA2Back.pedidos.dato.EstadoPedido;
import com.example.DA2Back.pedidos.dato.Pedido;
import com.example.DA2Back.pedidos.dato.PedidosRepository;
import com.example.DA2Back.pedidos.dto.CrearPedidoDTO;
import com.example.DA2Back.pedidos.negocio.ServicioDePedidos;
import com.example.DA2Back.repartidor.dato.EstadoRepartidor;
import com.example.DA2Back.repartidor.dato.Repartidor;
import com.example.DA2Back.repartidor.dato.RepartidorRepository;
import jakarta.jms.ConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.core.JmsTemplate;

import java.util.Enumeration;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Eje C con infraestructura REAL (Testcontainers): MySQL 8.4 y ActiveMQ 6.1.7, no mocks en memoria.
 *
 *  - Mensaje duplicado: se procesa una sola vez (consumidor idempotente).
 *  - Mensaje invalido: termina en la DLQ (ActiveMQ.DLQ).
 *  - Mensaje que falla N veces: termina en la DLQ con el pedido consistente, y se puede reprocesar.
 *  - Caida del broker: la operacion del usuario no queda inconsistente y, al volver, el sistema se
 *    recupera solo (publicador y consumidor reconectan, sin reiniciar la aplicacion).
 */
@EnabledIf("com.example.DA2Back.resiliencia.CondicionDocker#disponible")
class MensajeriaResilienciaIT extends ResilienciaBaseIT {

    private static final long ESPERA_MAX_MS = 90_000;
    private static final String COLA_SONDA = "resiliencia.sonda";

    @Autowired private ServicioDePedidos servicioDePedidos;
    @Autowired private PedidosRepository pedidos;
    @Autowired private RepartidorRepository repartidores;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private ComercioRepository comercios;
    @Autowired private DepositoRepository depositos;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JmsTemplate jmsTemplate;
    @Autowired private ConnectionFactory connectionFactory;

    private final Usuario admin = Usuario.builder().id(1L).rol(Rol.ADMIN).estado(EstadoUsuario.VALIDADO).build();
    private Long comercioId;
    private Long depositoId;
    private JmsTemplate lector;

    @BeforeEach
    void preparar() {
        // Aislamiento: ningun repartidor de otros tests compite por los pedidos de este.
        jdbc.update("update repartidores set estado = 'NO_DISPONIBLE'");

        lector = new JmsTemplate(connectionFactory);
        lector.setReceiveTimeout(500);
        vaciar(ContenedoresResiliencia.COLA);
        vaciar(ContenedoresResiliencia.DLQ);
        vaciar(COLA_SONDA);

        String sufijo = UUID.randomUUID().toString();
        Comercio comercio = comercios.save(Comercio.builder()
                .usuarioId(System.nanoTime())
                .nombreComercial("Comercio " + sufijo).razonSocial("Razon " + sufijo)
                .direccion("Av. Siempre Viva 123").CUIT("CUIT-" + sufijo)
                .telefono("1100000000").email(sufijo + "@test.com").build());
        Deposito deposito = new Deposito();
        deposito.setNombre("Deposito " + sufijo);
        deposito.setDireccion("Calle Falsa 456");
        deposito.setUsuarioId(System.nanoTime());
        deposito.setComercio(comercio);
        comercioId = comercio.getId();
        depositoId = depositos.save(deposito).getId();
    }

    // ------------------------------------------------------------------ mensaje duplicado

    @Test
    @DisplayName("Mensaje duplicado: el pedido se asigna una sola vez (consumidor idempotente)")
    void mensajeDuplicadoSeProcesaUnaSolaVez() {
        Repartidor repartidor = guardarRepartidor();
        Long pedidoId = crearPedidoListoParaRetirar();   // mensaje legitimo
        // La cola entrega "al menos una vez": el mismo mensaje llega dos veces mas.
        jmsTemplate.convertAndSend(ContenedoresResiliencia.COLA, String.valueOf(pedidoId));
        jmsTemplate.convertAndSend(ContenedoresResiliencia.COLA, String.valueOf(pedidoId));

        esperarHasta(() -> estadoDe(pedidoId) == EstadoPedido.ASIGNADO);
        esperarHasta(() -> profundidad(ContenedoresResiliencia.COLA) == 0);
        dormir(1_000); // margen para que un eventual segundo procesamiento (incorrecto) se note

        Pedido asignado = pedidos.findById(pedidoId).orElseThrow();
        assertEquals(repartidor.getId(), asignado.getRepartidor().getId());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from historial_estado_pedido where pedido_id = ? and estado = 'ASIGNADO'",
                Integer.class, pedidoId), "el pedido debe tener una unica asignacion en su historial");
        assertEquals(0, profundidad(ContenedoresResiliencia.DLQ),
                "un duplicado se descarta: no es un error ni debe ir a la DLQ");
    }

    // ------------------------------------------------------------------ DLQ

    @Test
    @DisplayName("Mensaje invalido: tras los reintentos termina en la DLQ y no queda en la cola principal")
    void mensajeInvalidoVaALaDlq() {
        jmsTemplate.convertAndSend(ContenedoresResiliencia.COLA, "esto-no-es-un-id-de-pedido");

        Object enDlq = esperarMensaje(ContenedoresResiliencia.DLQ);

        assertEquals("esto-no-es-un-id-de-pedido", enDlq);
        assertEquals(0, profundidad(ContenedoresResiliencia.COLA));
    }

    @Test
    @DisplayName("Mensaje que falla N veces va a la DLQ con el pedido consistente, y se puede reprocesar")
    void mensajeQueFallaVaALaDlqYSePuedeReprocesar() {
        // Sin repartidores DISPONIBLES el consumidor falla en cada entrega (SinRepartidorDisponibleException).
        Long pedidoId = crearPedidoListoParaRetirar();

        Object enDlq = esperarMensaje(ContenedoresResiliencia.DLQ);
        assertEquals(String.valueOf(pedidoId), enDlq);

        // Consistencia: el pedido sigue LISTO_PARA_RETIRAR y sin repartidor (asignable a mano).
        Pedido pendiente = pedidos.findById(pedidoId).orElseThrow();
        assertEquals(EstadoPedido.LISTO_PARA_RETIRAR, pendiente.getEstado());
        assertNull(pendiente.getRepartidor());

        // Reproceso: se resuelve la causa (aparece un repartidor) y el mensaje vuelve a la cola principal.
        Repartidor repartidor = guardarRepartidor();
        jmsTemplate.convertAndSend(ContenedoresResiliencia.COLA, (String) enDlq);

        esperarHasta(() -> estadoDe(pedidoId) == EstadoPedido.ASIGNADO);
        assertEquals(repartidor.getId(), pedidos.findById(pedidoId).orElseThrow().getRepartidor().getId());
    }

    // ------------------------------------------------------------------ caida del broker

    @Test
    @DisplayName("Caida del broker: la operacion no queda inconsistente y al volver el sistema se recupera solo")
    void caidaYRecuperacionDelBroker() {
        ContenedoresResiliencia.detenerBroker();
        try {
            // 1) Con el broker caido la operacion del usuario NO falla ni queda a medias.
            Long pedidoEnCaida = crearPedidoListoParaRetirar();
            Pedido pedido = pedidos.findById(pedidoEnCaida).orElseThrow();
            assertEquals(EstadoPedido.LISTO_PARA_RETIRAR, pedido.getEstado());
            assertNull(pedido.getRepartidor());

            // 2) Y el pedido sigue siendo operable: la asignacion manual funciona sin broker.
            Repartidor manual = guardarRepartidor();
            servicioDePedidos.asignarRepartidor(pedidoEnCaida, manual.getId());
            assertEquals(EstadoPedido.ASIGNADO, estadoDe(pedidoEnCaida));
        } finally {
            ContenedoresResiliencia.iniciarBroker();
        }

        // 3) Recuperacion automatica: sin reiniciar la app, la conexion del publicador vuelve a funcionar...
        esperarHasta(this::brokerAcepta);

        // 4) ...y el flujo asincrono completo (publicar -> consumir -> asignar) funciona de nuevo.
        jdbc.update("update repartidores set estado = 'NO_DISPONIBLE'");
        Repartidor automatico = guardarRepartidor();
        Long pedidoNuevo = crearPedidoListoParaRetirar();

        esperarHasta(() -> estadoDe(pedidoNuevo) == EstadoPedido.ASIGNADO);
        assertEquals(automatico.getId(), pedidos.findById(pedidoNuevo).orElseThrow().getRepartidor().getId());
        assertEquals(0, profundidad(ContenedoresResiliencia.COLA));
    }

    // ------------------------------------------------------------------ helpers

    private Long crearPedidoListoParaRetirar() {
        CrearPedidoDTO dto = new CrearPedidoDTO();
        dto.setComercioId(comercioId);
        dto.setDepositoId(depositoId);
        dto.setDireccionDestino("Destino " + UUID.randomUUID());
        Long id = servicioDePedidos.crearPedido(dto, admin).getId();
        servicioDePedidos.marcarListoParaRetirar(id, admin);   // publica el mensaje tras el commit
        return id;
    }

    private EstadoPedido estadoDe(Long pedidoId) {
        return pedidos.findById(pedidoId).orElseThrow().getEstado();
    }

    private Repartidor guardarRepartidor() {
        Usuario usuario = usuarios.save(Usuario.builder()
                .email("repartidor." + UUID.randomUUID() + "@test.com")
                .password("test").nombre("Repartidor").apellido("Resiliencia")
                .DNI("DNI-" + UUID.randomUUID()).telefono("1100000000")
                .rol(Rol.REPARTIDOR).estado(EstadoUsuario.VALIDADO).build());
        return repartidores.save(Repartidor.builder()
                .usuarioId(usuario.getId())
                .patente("PAT-" + UUID.randomUUID())
                .zona("Centro")
                .estado(EstadoRepartidor.DISPONIBLE)
                .activo(true).build());
    }

    /** Cantidad de mensajes en una cola, sin consumirlos. */
    private int profundidad(String cola) {
        Integer cantidad = lector.browse(cola, (session, browser) -> {
            int n = 0;
            Enumeration<?> mensajes = browser.getEnumeration();
            while (mensajes.hasMoreElements()) {
                mensajes.nextElement();
                n++;
            }
            return n;
        });
        return cantidad == null ? 0 : cantidad;
    }

    private void vaciar(String cola) {
        while (lector.receive(cola) != null) {
            // descartar restos de tests anteriores
        }
    }

    /** Espera un mensaje en la cola y lo consume (como lo haria una herramienta de reproceso). */
    private Object esperarMensaje(String cola) {
        JmsTemplate espera = new JmsTemplate(connectionFactory);
        espera.setReceiveTimeout(2_000);
        long limite = System.currentTimeMillis() + ESPERA_MAX_MS;
        while (System.currentTimeMillis() < limite) {
            Object mensaje = espera.receiveAndConvert(cola);
            if (mensaje != null) {
                return mensaje;
            }
        }
        throw new AssertionError("No llego ningun mensaje a la cola " + cola + " en " + ESPERA_MAX_MS + " ms");
    }

    /** true cuando una conexion nueva al broker puede publicar (el broker volvio y la app reconecto). */
    private boolean brokerAcepta() {
        try {
            jmsTemplate.convertAndSend(COLA_SONDA, "ping");
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void esperarHasta(BooleanSupplier condicion) {
        long limite = System.currentTimeMillis() + ESPERA_MAX_MS;
        while (System.currentTimeMillis() < limite) {
            try {
                if (condicion.getAsBoolean()) {
                    return;
                }
            } catch (RuntimeException e) {
                // el broker puede estar todavia levantando: se reintenta hasta el limite
            }
            dormir(200);
        }
        throw new AssertionError("La condicion no se cumplio en " + ESPERA_MAX_MS + " ms");
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Espera interrumpida", e);
        }
    }
}
