package com.example.DA2Back.pedidos;

import com.example.DA2Back.pedidos.dato.EstadoPedido;
import com.example.DA2Back.pedidos.dato.Pedido;
import com.example.DA2Back.pedidos.dto.PedidoResponseDTO;
import com.example.DA2Back.pedidos.negocio.EtagPedido;
import com.example.DA2Back.repartidor.dato.Repartidor;
import com.example.DA2Back.transportista.dato.Transportista;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ETag fuerte del pedido y evaluacion de If-Match (RFC 9110). */
class EtagPedidoTest {

    private static Pedido pedido(EstadoPedido estado) {
        return Pedido.builder().id(7L).estado(estado).build();
    }

    @Test
    @DisplayName("El ETag es fuerte: entre comillas y sin prefijo W/")
    void formatoFuerte() {
        String etag = EtagPedido.de(pedido(EstadoPedido.CREADO));

        assertTrue(etag.startsWith("\"") && etag.endsWith("\""), etag);
        assertFalse(etag.startsWith("W/"));
        assertEquals(34, etag.length(), "16 bytes en hexa + 2 comillas");
    }

    @Test
    @DisplayName("Mismo pedido, mismo ETag; calculado desde la entidad o desde el DTO da el mismo valor")
    void deterministaYCoherenteEntreEntidadYDto() {
        Pedido entidad = Pedido.builder().id(7L).estado(EstadoPedido.ASIGNADO)
                .repartidor(Repartidor.builder().id(3L).build())
                .transportista(Transportista.builder().id(9L).build())
                .codigoSeguimiento("SEG-1").build();
        PedidoResponseDTO dto = PedidoResponseDTO.builder().id(7L).estado(EstadoPedido.ASIGNADO)
                .repartidorId(3L).transportistaId(9L).codigoSeguimiento("SEG-1").build();

        assertEquals(EtagPedido.de(entidad), EtagPedido.de(entidad));
        assertEquals(EtagPedido.de(entidad), EtagPedido.de(dto));
    }

    @Test
    @DisplayName("Cada cambio de estado, repartidor o id produce un ETag distinto")
    void cambiaConElEstado() {
        String creado = EtagPedido.de(pedido(EstadoPedido.CREADO));

        assertNotEquals(creado, EtagPedido.de(pedido(EstadoPedido.LISTO_PARA_RETIRAR)));
        assertNotEquals(creado, EtagPedido.de(Pedido.builder().id(8L).estado(EstadoPedido.CREADO).build()));
        assertNotEquals(creado, EtagPedido.de(Pedido.builder().id(7L).estado(EstadoPedido.CREADO)
                .repartidor(Repartidor.builder().id(1L).build()).build()));
    }

    @Test
    @DisplayName("If-Match: coincidencia exacta, comodin y lista")
    void coincide() {
        String actual = EtagPedido.de(pedido(EstadoPedido.CREADO));

        assertTrue(EtagPedido.coincide(actual, actual));
        assertTrue(EtagPedido.coincide("*", actual));
        assertTrue(EtagPedido.coincide("\"otro\" , " + actual, actual));
    }

    @Test
    @DisplayName("If-Match: ETag viejo, debil, vacio o nulo no coinciden")
    void noCoincide() {
        String actual = EtagPedido.de(pedido(EstadoPedido.CREADO));
        String viejo = EtagPedido.de(pedido(EstadoPedido.LISTO_PARA_RETIRAR));

        assertFalse(EtagPedido.coincide(viejo, actual));
        assertFalse(EtagPedido.coincide("W/" + actual, actual), "la comparacion de If-Match es fuerte");
        assertFalse(EtagPedido.coincide("", actual));
        assertFalse(EtagPedido.coincide("   ", actual));
        assertFalse(EtagPedido.coincide(null, actual));
        assertFalse(EtagPedido.coincide(actual, null));
    }
}
