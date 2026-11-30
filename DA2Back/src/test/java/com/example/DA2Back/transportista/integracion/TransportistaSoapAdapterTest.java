package com.example.DA2Back.transportista.integracion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.DA2Back.transportista.excepcion.TransportistaNoDisponibleException;
import com.example.DA2Back.transportista.excepcion.TransportistaRechazoException;
import com.example.DA2Back.transportista.negocio.TransportistaExternoPort.CotizacionExterna;
import com.example.DA2Back.transportista.negocio.TransportistaExternoPort.EnvioExterno;
import com.example.DA2Back.transportista.negocio.TransportistaExternoPort.SolicitudEnvio;
import com.sun.net.httpserver.HttpServer;

/**
 * Prueba el adapter contra un servidor HTTP real (JDK) que responde XML SOAP: sin mocks del transporte.
 * Cubre los escenarios de resiliencia del Eje C (Fault de negocio/tecnico, timeout, breaker).
 */
class TransportistaSoapAdapterTest {

    private static final String NS = "http://transportista.legado.example/envios";
    private static final SolicitudEnvio SOLICITUD = new SolicitudEnvio("PED-1", "Deposito 1", "Calle 123", 3);

    private HttpServer server;
    private final AtomicInteger llamadas = new AtomicInteger();
    private final AtomicReference<String> ultimoRequest = new AtomicReference<>();
    private final AtomicReference<String> ultimoContentType = new AtomicReference<>();

    @AfterEach
    void detener() {
        if (server != null) server.stop(0);
    }

    // ------------------------------------------------------------ helpers

    private record Respuesta(int status, String xml, long demoraMs) {
        static Respuesta ok(String xml) { return new Respuesta(200, xml, 0); }
        static Respuesta fault(String xml) { return new Respuesta(500, xml, 0); }
    }

    private static String env(String body) {
        return "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"><S:Body>" + body
                + "</S:Body></S:Envelope>";
    }

    private static final String ALTA_OK = env("<ns2:altaEnvioResponse xmlns:ns2=\"" + NS + "\"><resultado>"
            + "<codigoEnvio>ENV-1</codigoEnvio><codigoSeguimiento>TRK-1</codigoSeguimiento>"
            + "<estado>REGISTRADO</estado></resultado></ns2:altaEnvioResponse>");
    private static final String COTIZ_OK = env("<ns2:cotizarEnvioResponse xmlns:ns2=\"" + NS + "\"><resultado>"
            + "<tarifa>2250.00</tarifa><moneda>ARS</moneda><plazoHoras>48</plazoHoras></resultado>"
            + "</ns2:cotizarEnvioResponse>");
    private static final String FAULT_TECNICO = env(
            "<S:Fault><faultcode>S:Server</faultcode><faultstring>boom</faultstring></S:Fault>");
    private static final String FAULT_NEGOCIO = env("<S:Fault><faultcode>S:Server</faultcode>"
            + "<faultstring>x</faultstring><detail><ns2:TransportistaFault xmlns:ns2=\"" + NS + "\">"
            + "<codigo>CAPACIDAD_EXCEDIDA</codigo><mensaje>Maximo 50 objetos</mensaje>"
            + "</ns2:TransportistaFault></detail></S:Fault>");

    /** Levanta el servidor; el handler recibe el N.º de llamada (1, 2, ...) y decide la respuesta. */
    private String levantar(Function<Integer, Respuesta> handler) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.createContext("/t", ex -> {
            int n = llamadas.incrementAndGet();
            ultimoRequest.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ultimoContentType.set(ex.getRequestHeaders().getFirst("Content-Type"));
            Respuesta r = handler.apply(n);
            try {
                if (r.demoraMs() > 0) Thread.sleep(r.demoraMs());
                byte[] b = r.xml().getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(r.status(), b.length);
                ex.getResponseBody().write(b);
            } catch (Exception ignorada) {
                // el cliente ya cerro por timeout
            } finally {
                ex.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/t";
    }

    private TransportistaSoapAdapter adapter(String url, long timeoutMs, int intentos, int umbral, long aperturaMs) {
        return new TransportistaSoapAdapter(url, timeoutMs, intentos, umbral, aperturaMs);
    }

    // ------------------------------------------------------------ caminos felices

    @Test
    @DisplayName("altaEnvio: mapea la respuesta SOAP y envia Envelope SOAP 1.1 con referencia idempotente")
    void altaEnvioOk() throws Exception {
        String url = levantar(n -> Respuesta.ok(ALTA_OK));

        EnvioExterno envio = adapter(url, 1000, 2, 3, 30_000).altaEnvio(
                new SolicitudEnvio("LOGIRED-PED-9", "Dep & Co", "Calle 123", 3));

        assertEquals(new EnvioExterno("ENV-1", "TRK-1", "REGISTRADO"), envio);
        assertEquals(1, llamadas.get());
        assertTrue(ultimoContentType.get().startsWith("text/xml"));
        String req = ultimoRequest.get();
        assertTrue(req.contains("<tns:altaEnvio>"));
        assertTrue(req.contains("<referenciaExterna>LOGIRED-PED-9</referenciaExterna>"));
        assertTrue(req.contains("<direccionOrigen>Dep &amp; Co</direccionOrigen>"));
        assertTrue(req.contains("<cantidadObjetos>3</cantidadObjetos>"));
    }

    @Test
    @DisplayName("cotizar: mapea tarifa, moneda y plazo; no envia referenciaExterna")
    void cotizarOk() throws Exception {
        String url = levantar(n -> Respuesta.ok(COTIZ_OK));

        CotizacionExterna c = adapter(url, 1000, 2, 3, 30_000).cotizar(SOLICITUD);

        assertEquals(new BigDecimal("2250.00"), c.tarifa());
        assertEquals("ARS", c.moneda());
        assertEquals(48, c.plazoHoras());
        assertTrue(ultimoRequest.get().contains("<tns:cotizarEnvio>"));
        assertTrue(!ultimoRequest.get().contains("referenciaExterna"));
    }

    @Test
    @DisplayName("consultarEnvio: envia el codigo y mapea el envio")
    void consultarOk() throws Exception {
        String url = levantar(n -> Respuesta.ok(ALTA_OK.replace("altaEnvioResponse", "consultarEnvioResponse")));

        EnvioExterno envio = adapter(url, 1000, 2, 3, 30_000).consultarEnvio("ENV-1");

        assertEquals("ENV-1", envio.codigoEnvio());
        assertTrue(ultimoRequest.get().contains("<codigoEnvio>ENV-1</codigoEnvio>"));
    }

    // ------------------------------------------------------------ fallas

    @Test
    @DisplayName("Fault de negocio -> TransportistaRechazoException con codigo, SIN reintento")
    void faultNegocioSinReintento() throws Exception {
        String url = levantar(n -> Respuesta.fault(FAULT_NEGOCIO));

        TransportistaRechazoException ex = assertThrows(TransportistaRechazoException.class,
                () -> adapter(url, 1000, 3, 3, 30_000).altaEnvio(SOLICITUD));

        assertEquals("CAPACIDAD_EXCEDIDA", ex.getCodigo());
        assertEquals("Maximo 50 objetos", ex.getMessage());
        assertEquals(1, llamadas.get());
    }

    @Test
    @DisplayName("Fault tecnico -> NoDisponible tras agotar los intentos (reintento acotado)")
    void faultTecnicoAgotaIntentos() throws Exception {
        String url = levantar(n -> Respuesta.fault(FAULT_TECNICO));

        TransportistaNoDisponibleException ex = assertThrows(TransportistaNoDisponibleException.class,
                () -> adapter(url, 1000, 3, 10, 30_000).altaEnvio(SOLICITUD));

        assertEquals(3, llamadas.get());
        assertTrue(ex.getMessage().contains("3 intentos"));
        assertTrue(!ex.getMessage().contains("boom")); // el detalle crudo del Fault no sube al usuario
    }

    @Test
    @DisplayName("Falla transitoria: el reintento recupera y devuelve el envio")
    void reintentoRecupera() throws Exception {
        String url = levantar(n -> n == 1 ? Respuesta.fault(FAULT_TECNICO) : Respuesta.ok(ALTA_OK));

        EnvioExterno envio = adapter(url, 1000, 2, 3, 30_000).altaEnvio(SOLICITUD);

        assertEquals("ENV-1", envio.codigoEnvio());
        assertEquals(2, llamadas.get());
    }

    @Test
    @DisplayName("Sin respuesta en el timeout -> NoDisponible acotado (intentos x timeout), sin colgarse")
    void timeoutEfectivo() throws Exception {
        String url = levantar(n -> new Respuesta(200, ALTA_OK, 3_000));

        long t0 = System.currentTimeMillis();
        assertThrows(TransportistaNoDisponibleException.class,
                () -> adapter(url, 400, 2, 10, 30_000).altaEnvio(SOLICITUD));
        long ms = System.currentTimeMillis() - t0;

        assertEquals(2, llamadas.get());
        assertTrue(ms < 2_500, "El timeout debe cortar la espera: " + ms + " ms");
    }

    @Test
    @DisplayName("Servidor caido (conexion rechazada) -> NoDisponible")
    void servidorCaido() throws Exception {
        String url = levantar(n -> Respuesta.ok(ALTA_OK));
        server.stop(0);

        assertThrows(TransportistaNoDisponibleException.class,
                () -> adapter(url, 500, 1, 3, 30_000).altaEnvio(SOLICITUD));
    }

    @Test
    @DisplayName("Respuesta con DOCTYPE (XXE) -> NoDisponible, no se resuelven entidades")
    void respuestaConDoctype() throws Exception {
        String url = levantar(n -> Respuesta.ok("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>"));

        TransportistaNoDisponibleException ex = assertThrows(TransportistaNoDisponibleException.class,
                () -> adapter(url, 1000, 1, 3, 30_000).altaEnvio(SOLICITUD));

        assertNotNull(ex.getCause());
    }

    @Test
    @DisplayName("Respuesta incompleta (falta codigoSeguimiento) -> NoDisponible")
    void respuestaIncompleta() throws Exception {
        String url = levantar(n -> Respuesta.ok(env("<ns2:altaEnvioResponse xmlns:ns2=\"" + NS
                + "\"><resultado><codigoEnvio>ENV-1</codigoEnvio><estado>REGISTRADO</estado></resultado>"
                + "</ns2:altaEnvioResponse>")));

        assertThrows(TransportistaNoDisponibleException.class,
                () -> adapter(url, 1000, 1, 3, 30_000).altaEnvio(SOLICITUD));
    }

    @Test
    @DisplayName("HTTP inesperado (404) -> NoDisponible")
    void httpInesperado() throws Exception {
        String url = levantar(n -> new Respuesta(404, "no", 0));

        assertThrows(TransportistaNoDisponibleException.class,
                () -> adapter(url, 1000, 1, 3, 30_000).altaEnvio(SOLICITUD));
    }

    // ------------------------------------------------------------ circuit breaker

    @Test
    @DisplayName("Tras N operaciones fallidas el circuito abre y rechaza SIN llamar al legado")
    void breakerAbreYFallaRapido() throws Exception {
        String url = levantar(n -> Respuesta.fault(FAULT_TECNICO));
        TransportistaSoapAdapter adapter = adapter(url, 1000, 1, 2, 60_000);

        assertThrows(TransportistaNoDisponibleException.class, () -> adapter.altaEnvio(SOLICITUD));
        assertThrows(TransportistaNoDisponibleException.class, () -> adapter.altaEnvio(SOLICITUD));
        int antes = llamadas.get();

        TransportistaNoDisponibleException ex = assertThrows(TransportistaNoDisponibleException.class,
                () -> adapter.altaEnvio(SOLICITUD));

        assertEquals(2, antes);
        assertEquals(antes, llamadas.get());
        assertTrue(ex.getMessage().contains("Circuito abierto"));
    }

    @Test
    @DisplayName("Pasado el tiempo de apertura, la sonda exitosa cierra el circuito")
    void breakerSeRecupera() throws Exception {
        String url = levantar(n -> n <= 2 ? Respuesta.fault(FAULT_TECNICO) : Respuesta.ok(ALTA_OK));
        TransportistaSoapAdapter adapter = adapter(url, 1000, 1, 2, 200);

        assertThrows(TransportistaNoDisponibleException.class, () -> adapter.altaEnvio(SOLICITUD));
        assertThrows(TransportistaNoDisponibleException.class, () -> adapter.altaEnvio(SOLICITUD));
        Thread.sleep(300);

        assertEquals("ENV-1", adapter.altaEnvio(SOLICITUD).codigoEnvio());
        assertEquals("ENV-1", adapter.altaEnvio(SOLICITUD).codigoEnvio()); // ya cerrado
    }

    @Test
    @DisplayName("Los rechazos de negocio NO abren el circuito (el servicio esta vivo)")
    void rechazosNoAbrenBreaker() throws Exception {
        String url = levantar(n -> Respuesta.fault(FAULT_NEGOCIO));
        TransportistaSoapAdapter adapter = adapter(url, 1000, 1, 1, 60_000);

        for (int i = 0; i < 3; i++) {
            assertThrows(TransportistaRechazoException.class, () -> adapter.altaEnvio(SOLICITUD));
        }
        assertEquals(3, llamadas.get());
    }
}
