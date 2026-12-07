package com.example.DA2Back.pedidos.negocio;

import com.example.DA2Back.pedidos.dato.EstadoPedido;
import com.example.DA2Back.pedidos.dato.Pedido;
import com.example.DA2Back.pedidos.dto.PedidoResponseDTO;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * ETag (validador fuerte, RFC 9110 seccion 8.8.3) de la representacion de un Pedido.
 *
 * Se deriva del estado del ciclo de vida: id, estado, repartidor, transportista y codigo de
 * seguimiento. Cada transicion cambia el estado (el ciclo no tiene vueltas atras) y por lo tanto
 * el ETag; no hace falta una columna de version ni cambios de esquema. Se calcula igual desde la
 * entidad (precondicion If-Match, con el pedido bloqueado) que desde el DTO (cabecera ETag de
 * la respuesta), asi el valor que el cliente recibe es el que el servidor compara despues.
 */
public final class EtagPedido {

    private EtagPedido() {
    }

    public static String de(Pedido pedido) {
        return calcular(
                pedido.getId(),
                pedido.getEstado(),
                pedido.getRepartidor() != null ? pedido.getRepartidor().getId() : null,
                pedido.getTransportista() != null ? pedido.getTransportista().getId() : null,
                pedido.getCodigoSeguimiento());
    }

    public static String de(PedidoResponseDTO dto) {
        return calcular(
                dto.getId(),
                dto.getEstado(),
                dto.getRepartidorId(),
                dto.getTransportistaId(),
                dto.getCodigoSeguimiento());
    }

    /**
     * Evalua If-Match con comparacion fuerte: "*" coincide con cualquier representacion existente;
     * una lista separada por comas coincide si alguno de sus ETags es igual al actual. Un ETag
     * debil (W/"...") o una cabecera vacia nunca coinciden.
     */
    public static boolean coincide(String ifMatch, String etagActual) {
        if (ifMatch == null || etagActual == null) {
            return false;
        }
        for (String candidato : ifMatch.split(",")) {
            String valor = candidato.trim();
            if (valor.equals("*") || valor.equals(etagActual)) {
                return true;
            }
        }
        return false;
    }

    private static String calcular(Long id, EstadoPedido estado, Long repartidorId,
                                   Long transportistaId, String codigoSeguimiento) {
        String base = id + "|" + estado + "|" + repartidorId + "|" + transportistaId + "|" + codigoSeguimiento;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(base.getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(hash, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
