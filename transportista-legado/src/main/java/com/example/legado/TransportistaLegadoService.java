package com.example.legado;

import java.math.BigDecimal;

import jakarta.jws.WebMethod;
import jakarta.jws.WebParam;
import jakarta.jws.WebResult;
import jakarta.jws.WebService;
import jakarta.jws.soap.SOAPBinding;

/**
 * Sistema externo LEGADO del transportista (simulado), expuesto por SOAP 1.1
 * document/literal wrapped (recomendacion WS-I Basic Profile).
 *
 * Es una fachada (ADR-003): no tiene logica propia de persistencia, delega en {@link EnvioStore}.
 *
 * Ganchos de prueba (solo para demo/QA del mock):
 *   - direccionDestino contiene "[LENTO]"  -> demora 8 s (prueba de timeout)
 *   - direccionDestino contiene "[ERROR]"  -> falla tecnica (SOAP Fault Server sin detalle)
 */
@WebService(name = "TransportistaLegadoPortType",
        serviceName = "TransportistaLegadoService",
        portName = "TransportistaLegadoPort",
        targetNamespace = TransportistaLegadoService.NS)
@SOAPBinding(style = SOAPBinding.Style.DOCUMENT, use = SOAPBinding.Use.LITERAL,
        parameterStyle = SOAPBinding.ParameterStyle.WRAPPED)
public class TransportistaLegadoService {

    public static final String NS = "http://transportista.legado.example/envios";
    static final int MAX_OBJETOS = 50;

    private final EnvioStore store = new EnvioStore();

    @WebMethod(operationName = "cotizarEnvio")
    @WebResult(name = "resultado")
    public CotizacionEnvio cotizarEnvio(
            @WebParam(name = "direccionOrigen") String direccionOrigen,
            @WebParam(name = "direccionDestino") String direccionDestino,
            @WebParam(name = "cantidadObjetos") int cantidadObjetos) throws TransportistaFault {
        validar(direccionOrigen, direccionDestino, cantidadObjetos);
        simularFallas(direccionDestino);
        CotizacionEnvio c = new CotizacionEnvio();
        c.setTarifa(tarifa(cantidadObjetos));
        c.setMoneda("ARS");
        c.setPlazoHoras(48);
        return c;
    }

    /** Idempotente por referenciaExterna: reintentar no duplica el envio. */
    @WebMethod(operationName = "altaEnvio")
    @WebResult(name = "resultado")
    public EnvioLegado altaEnvio(
            @WebParam(name = "referenciaExterna") String referenciaExterna,
            @WebParam(name = "direccionOrigen") String direccionOrigen,
            @WebParam(name = "direccionDestino") String direccionDestino,
            @WebParam(name = "cantidadObjetos") int cantidadObjetos) throws TransportistaFault {
        if (referenciaExterna == null || referenciaExterna.isBlank()) {
            throw new TransportistaFault("REFERENCIA_INVALIDA", "La referencia externa es obligatoria");
        }
        validar(direccionOrigen, direccionDestino, cantidadObjetos);
        simularFallas(direccionDestino);
        return store.altaIdempotente(referenciaExterna.trim(), tarifa(cantidadObjetos));
    }

    @WebMethod(operationName = "consultarEnvio")
    @WebResult(name = "resultado")
    public EnvioLegado consultarEnvio(
            @WebParam(name = "codigoEnvio") String codigoEnvio) throws TransportistaFault {
        return store.buscar(codigoEnvio).orElseThrow(() ->
                new TransportistaFault("ENVIO_INEXISTENTE", "No existe el envio " + codigoEnvio));
    }

    // ------------------------------------------------------------------

    private static void validar(String origen, String destino, int objetos) throws TransportistaFault {
        if (origen == null || origen.isBlank() || destino == null || destino.isBlank()) {
            throw new TransportistaFault("DIRECCION_INVALIDA", "Origen y destino son obligatorios");
        }
        if (objetos <= 0) {
            throw new TransportistaFault("CANTIDAD_INVALIDA", "La cantidad de objetos debe ser positiva");
        }
        if (objetos > MAX_OBJETOS) {
            throw new TransportistaFault("CAPACIDAD_EXCEDIDA",
                    "El transportista admite hasta " + MAX_OBJETOS + " objetos por envio");
        }
    }

    private static BigDecimal tarifa(int objetos) {
        return BigDecimal.valueOf(1800).add(BigDecimal.valueOf(150L * objetos)).setScale(2);
    }

    private static void simularFallas(String destino) {
        if (destino.contains("[LENTO]")) {
            try {
                Thread.sleep(8000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (destino.contains("[ERROR]")) {
            throw new IllegalStateException("Falla interna simulada del sistema legado");
        }
    }
}
