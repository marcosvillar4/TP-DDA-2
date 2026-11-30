package com.example.DA2Back.transportista.integracion;

import java.math.BigDecimal;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.example.DA2Back.transportista.negocio.TransportistaExternoPort;

/**
 * Adapter local (comportamiento previo): se usa cuando el SOAP no esta habilitado
 * (tests y desarrollo sin el servicio legado). Activar el real con app.transportista.soap.habilitado=true.
 */
@Component
@ConditionalOnProperty(name = "app.transportista.soap.habilitado", havingValue = "false", matchIfMissing = true)
public class TransportistaSimuladoAdapter implements TransportistaExternoPort {

    @Override
    public CotizacionExterna cotizar(SolicitudEnvio s) {
        return new CotizacionExterna(BigDecimal.valueOf(1800 + 150L * s.cantidadObjetos()), "ARS", 48);
    }

    @Override
    public EnvioExterno altaEnvio(SolicitudEnvio s) {
        return new EnvioExterno(codigo("ENV-", 12), codigo("TRK-", 14), "REGISTRADO");
    }

    @Override
    public EnvioExterno consultarEnvio(String codigoEnvio) {
        return new EnvioExterno(codigoEnvio, codigo("TRK-", 14), "REGISTRADO");
    }

    private static String codigo(String prefijo, int largo) {
        return prefijo + UUID.randomUUID().toString().replace("-", "").substring(0, largo).toUpperCase();
    }
}
