package com.example.DA2Back.pedidos.negocio.state;

import com.example.DA2Back.pedidos.dato.EstadoPedido;
import com.example.DA2Back.pedidos.dato.Pedido;
import org.springframework.stereotype.Component;

@Component
public class EstadoAsignado implements IEstadoPedido {
    @Override
    public void marcarRetirado(Pedido pedido) {
        pedido.setEstado(EstadoPedido.RETIRADO);
    }

    @Override
    public void cancelar(Pedido pedido) {
        pedido.setEstado(EstadoPedido.CANCELADO);
    }
}
