package com.example.DA2Back.transportista.negocio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.example.DA2Back.pedidos.dato.Pedido;
import com.example.DA2Back.pedidos.dato.PedidosRepository;
import com.example.DA2Back.pedidos.dato.TipoEnvio;
import com.example.DA2Back.transportista.dato.EstadoTransportista;
import com.example.DA2Back.transportista.dato.Transportista;
import com.example.DA2Back.transportista.dato.TransportistaRepository;
import com.example.DA2Back.transportista.excepcion.TransportistaNoDisponibleException;
import com.example.DA2Back.transportista.excepcion.TransportistaRechazoException;
import com.example.DA2Back.transportista.negocio.TransportistaExternoPort.EnvioExterno;
import com.example.DA2Back.transportista.negocio.TransportistaExternoPort.SolicitudEnvio;

@ExtendWith(MockitoExtension.class)
class TransportistaServiceAsignacionTest {

    @Mock private TransportistaRepository transportistaRepository;
    @Mock private PedidosRepository pedidosRepository;
    @Mock private TransportistaExternoPort transportistaExterno;
    @InjectMocks private TransportistaService service;

    private Transportista transportista;
    private Pedido pedido;

    @BeforeEach
    void setUp() {
        transportista = Transportista.builder().empresa("Andreani").estado(EstadoTransportista.DISPONIBLE)
                .activo(true).build();
        pedido = Pedido.builder().id(7L).tipoEnvio(TipoEnvio.EXTERNO)
                .direccionOrigen("Deposito 1").direccionDestino("Calle 123").cantidadObjetos(3).build();
    }

    @Test
    @DisplayName("Asigna: da de alta en el legado con referencia idempotente y guarda los codigos devueltos")
    void asignaConCodigosDelLegado() {
        when(transportistaRepository.findFirstByActivoTrueAndEstadoOrderByIdAsc(EstadoTransportista.DISPONIBLE))
                .thenReturn(Optional.of(transportista));
        when(transportistaExterno.altaEnvio(any())).thenReturn(new EnvioExterno("ENV-9", "TRK-9", "REGISTRADO"));

        service.asignarParaPedido(pedido);

        ArgumentCaptor<SolicitudEnvio> captor = ArgumentCaptor.forClass(SolicitudEnvio.class);
        verify(transportistaExterno).altaEnvio(captor.capture());
        assertEquals(new SolicitudEnvio("LOGIRED-PED-7", "Deposito 1", "Calle 123", 3), captor.getValue());
        assertEquals("ENV-9", pedido.getCodigoEnvio());
        assertEquals("TRK-9", pedido.getCodigoSeguimiento());
        assertSame(transportista, pedido.getTransportista());
        assertEquals(EstadoTransportista.EN_SERVICIO, transportista.getEstado());
        verify(transportistaRepository).save(transportista);
    }

    @Test
    @DisplayName("Cantidad de objetos null o menor a 1 se envia como 1")
    void cantidadMinimaUno() {
        when(transportistaRepository.findFirstByActivoTrueAndEstadoOrderByIdAsc(EstadoTransportista.DISPONIBLE))
                .thenReturn(Optional.of(transportista));
        when(transportistaExterno.altaEnvio(any())).thenReturn(new EnvioExterno("E", "T", "REGISTRADO"));
        pedido.setCantidadObjetos(null);

        service.asignarParaPedido(pedido);

        ArgumentCaptor<SolicitudEnvio> captor = ArgumentCaptor.forClass(SolicitudEnvio.class);
        verify(transportistaExterno).altaEnvio(captor.capture());
        assertEquals(1, captor.getValue().cantidadObjetos());
    }

    @Test
    @DisplayName("Sin transportistas disponibles: falla y NO llama al sistema externo")
    void sinTransportistas() {
        when(transportistaRepository.findFirstByActivoTrueAndEstadoOrderByIdAsc(EstadoTransportista.DISPONIBLE))
                .thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () -> service.asignarParaPedido(pedido));

        verifyNoInteractions(transportistaExterno);
    }

    @Test
    @DisplayName("Transportista externo caido: propaga la falla y no deja al transportista EN_SERVICIO")
    void externoCaido() {
        when(transportistaRepository.findFirstByActivoTrueAndEstadoOrderByIdAsc(EstadoTransportista.DISPONIBLE))
                .thenReturn(Optional.of(transportista));
        when(transportistaExterno.altaEnvio(any())).thenThrow(new TransportistaNoDisponibleException("timeout"));

        assertThrows(TransportistaNoDisponibleException.class, () -> service.asignarParaPedido(pedido));

        assertEquals(EstadoTransportista.DISPONIBLE, transportista.getEstado());
        assertNull(pedido.getCodigoEnvio());
        assertNull(pedido.getTransportista());
        verify(transportistaRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rechazo de negocio del legado: se propaga sin asignar nada")
    void rechazoDeNegocio() {
        when(transportistaRepository.findFirstByActivoTrueAndEstadoOrderByIdAsc(EstadoTransportista.DISPONIBLE))
                .thenReturn(Optional.of(transportista));
        when(transportistaExterno.altaEnvio(any()))
                .thenThrow(new TransportistaRechazoException("CAPACIDAD_EXCEDIDA", "Maximo 50 objetos"));

        TransportistaRechazoException ex = assertThrows(TransportistaRechazoException.class,
                () -> service.asignarParaPedido(pedido));

        assertEquals("CAPACIDAD_EXCEDIDA", ex.getCodigo());
        assertNull(pedido.getTransportista());
        assertEquals(EstadoTransportista.DISPONIBLE, transportista.getEstado());
    }
}
