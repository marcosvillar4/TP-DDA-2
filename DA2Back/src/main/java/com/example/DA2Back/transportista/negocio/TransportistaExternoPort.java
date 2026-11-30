package com.example.DA2Back.transportista.negocio;

import java.math.BigDecimal;

/**
 * Puerto hacia el sistema externo del transportista (ADR-001: Adapter).
 * El dominio solo conoce esta interfaz; no sabe si detras hay SOAP, REST o un simulador.
 */
public interface TransportistaExternoPort {

    record SolicitudEnvio(String referencia, String origen, String destino, int cantidadObjetos) { }

    record CotizacionExterna(BigDecimal tarifa, String moneda, int plazoHoras) { }

    record EnvioExterno(String codigoEnvio, String codigoSeguimiento, String estado) { }

    CotizacionExterna cotizar(SolicitudEnvio solicitud);

    /** Idempotente por {@code referencia}: reintentar no duplica el envio. */
    EnvioExterno altaEnvio(SolicitudEnvio solicitud);

    EnvioExterno consultarEnvio(String codigoEnvio);
}
