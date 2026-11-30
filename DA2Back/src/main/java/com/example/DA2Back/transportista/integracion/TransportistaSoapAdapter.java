package com.example.DA2Back.transportista.integracion;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.example.DA2Back.transportista.excepcion.TransportistaNoDisponibleException;
import com.example.DA2Back.transportista.excepcion.TransportistaRechazoException;
import com.example.DA2Back.transportista.negocio.TransportistaExternoPort;

/**
 * Adapter (ADR-001) del sistema legado SOAP al puerto del dominio, con
 * timeout + reintento acotado + Circuit Breaker (ADR-002).
 *
 * Presupuesto de tiempo por operacion: intentos x timeout (2 x 2,5 s = 5 s por defecto).
 * Fault de negocio -> TransportistaRechazoException (sin reintento).
 * Falla tecnica    -> TransportistaNoDisponibleException (el Fault crudo nunca llega al usuario).
 */
@Component
@ConditionalOnProperty(name = "app.transportista.soap.habilitado", havingValue = "true")
public class TransportistaSoapAdapter implements TransportistaExternoPort {

    private static final Logger log = LoggerFactory.getLogger(TransportistaSoapAdapter.class);

    @FunctionalInterface
    private interface Mapeo<T> {
        T aplicar(Map<String, String> campos) throws IOException;
    }

    private final SoapEnvioClient client;
    private final CircuitBreaker breaker;
    private final int intentos;

    public TransportistaSoapAdapter(
            @Value("${app.transportista.soap.url:http://localhost:8090/transportista/envios}") String url,
            @Value("${app.transportista.soap.timeout-ms:2500}") long timeoutMs,
            @Value("${app.transportista.soap.intentos:2}") int intentos,
            @Value("${app.transportista.soap.breaker.fallas:3}") int fallasParaAbrir,
            @Value("${app.transportista.soap.breaker.apertura-ms:30000}") long aperturaMs) {
        this.client = new SoapEnvioClient(url, Duration.ofMillis(1000), Duration.ofMillis(timeoutMs));
        this.breaker = new CircuitBreaker(fallasParaAbrir, aperturaMs);
        this.intentos = Math.max(1, intentos);
    }

    @Override
    public CotizacionExterna cotizar(SolicitudEnvio s) {
        return ejecutar("cotizarEnvio", parametros(null, s), c ->
                new CotizacionExterna(new BigDecimal(requerido(c, "tarifa")), requerido(c, "moneda"),
                        Integer.parseInt(requerido(c, "plazoHoras"))));
    }

    @Override
    public EnvioExterno altaEnvio(SolicitudEnvio s) {
        return ejecutar("altaEnvio", parametros(s.referencia(), s), this::aEnvio);
    }

    @Override
    public EnvioExterno consultarEnvio(String codigoEnvio) {
        LinkedHashMap<String, String> p = new LinkedHashMap<>();
        p.put("codigoEnvio", codigoEnvio);
        return ejecutar("consultarEnvio", p, this::aEnvio);
    }

    // ------------------------------------------------------------------

    private <T> T ejecutar(String operacion, LinkedHashMap<String, String> params, Mapeo<T> mapeo) {
        if (!breaker.permitir()) {
            log.warn("Transportista SOAP: circuito abierto, se rechaza {} sin llamar", operacion);
            throw new TransportistaNoDisponibleException("Circuito abierto hacia el transportista externo");
        }
        Exception ultima = null;
        for (int i = 1; i <= intentos; i++) {
            try {
                T resultado = mapeo.aplicar(client.invocar(operacion, params));
                breaker.exito();
                log.info("Transportista SOAP: operacion {} completada correctamente en intento {}/{}",
                        operacion, i, intentos);
                return resultado;
            } catch (SoapEnvioClient.SoapFaultException f) {
                if (!f.esTecnico()) {
                    breaker.exito(); // el servicio respondio: no es una falla de disponibilidad
                    throw new TransportistaRechazoException(f.codigo(), f.mensaje());
                }
                ultima = f;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                breaker.falla();
                throw new TransportistaNoDisponibleException("Llamada al transportista interrumpida", e);
            } catch (IOException | RuntimeException e) { // timeout, red, XML invalido, respuesta incompleta
                ultima = e;
            }
            log.warn("Transportista SOAP {}: intento {}/{} fallido ({})", operacion, i, intentos,
                    ultima.getClass().getSimpleName());
        }
        breaker.falla();
        throw new TransportistaNoDisponibleException(
                "El transportista externo no respondio tras " + intentos + " intentos", ultima);
    }

    private static LinkedHashMap<String, String> parametros(String referencia, SolicitudEnvio s) {
        LinkedHashMap<String, String> p = new LinkedHashMap<>();
        if (referencia != null) p.put("referenciaExterna", referencia);
        p.put("direccionOrigen", s.origen());
        p.put("direccionDestino", s.destino());
        p.put("cantidadObjetos", String.valueOf(s.cantidadObjetos()));
        return p;
    }

    private EnvioExterno aEnvio(Map<String, String> c) throws IOException {
        return new EnvioExterno(requerido(c, "codigoEnvio"), requerido(c, "codigoSeguimiento"),
                requerido(c, "estado"));
    }

    private static String requerido(Map<String, String> c, String campo) throws IOException {
        String v = c.get(campo);
        if (v == null || v.isBlank()) throw new IOException("Respuesta sin campo " + campo);
        return v.trim();
    }
}
