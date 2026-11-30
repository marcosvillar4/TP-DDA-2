package com.example.legado;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.xml.ws.Endpoint;

/**
 * Prueba de contrato sobre el servicio REAL publicado (Metro): valida el WSDL generado y el
 * intercambio SOAP por HTTP con el mismo formato de Envelope que usa el cliente del backend.
 */
class TransportistaLegadoContratoTest {

    private static final String NS = "http://transportista.legado.example/envios";
    private static Endpoint endpoint;
    private static String url;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @BeforeAll
    static void publicar() throws Exception {
        int puerto;
        try (ServerSocket s = new ServerSocket(0)) {
            puerto = s.getLocalPort();
        }
        url = "http://127.0.0.1:" + puerto + "/transportista/envios";
        endpoint = Endpoint.publish(url, new TransportistaLegadoService());
    }

    @AfterAll
    static void detener() {
        if (endpoint != null) endpoint.stop();
    }

    private static HttpResponse<String> get(String u) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(u)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> soap(String operacion, String cuerpoXml) throws Exception {
        String envelope = "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:tns=\""
                + NS + "\"><soapenv:Header/><soapenv:Body><tns:" + operacion + ">" + cuerpoXml + "</tns:" + operacion
                + "></soapenv:Body></soapenv:Envelope>";
        return post(envelope);
    }

    private static HttpResponse<String> post(String xml) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "text/xml; charset=utf-8").header("SOAPAction", "\"\"")
                .POST(HttpRequest.BodyPublishers.ofString(xml)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String campo(String xml, String nombre) {
        Matcher m = Pattern.compile("<" + nombre + ">([^<]*)</" + nombre + ">").matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    // ------------------------------------------------------------------ WSDL

    @Test
    @DisplayName("WSDL publicado: namespace, portType, 3 operaciones, binding document/literal y endpoint")
    void wsdlExponeElContrato() throws Exception {
        HttpResponse<String> r = get(url + "?wsdl");
        String wsdl = r.body();

        assertEquals(200, r.statusCode());
        assertTrue(wsdl.contains("targetNamespace=\"" + NS + "\""));
        assertTrue(wsdl.contains("name=\"TransportistaLegadoPortType\""));
        assertTrue(wsdl.contains("operation name=\"cotizarEnvio\""));
        assertTrue(wsdl.contains("operation name=\"altaEnvio\""));
        assertTrue(wsdl.contains("operation name=\"consultarEnvio\""));
        assertTrue(wsdl.contains("style=\"document\""));
        assertTrue(wsdl.contains("use=\"literal\""));
        assertTrue(wsdl.contains("name=\"TransportistaLegadoService\""));
        assertTrue(wsdl.contains("soap:address") || wsdl.contains("address location"));
    }

    @Test
    @DisplayName("WSDL: el Fault de negocio TransportistaFault esta declarado (con codigo y mensaje)")
    void wsdlDeclaraElFault() throws Exception {
        String wsdl = get(url + "?wsdl").body();
        String xsd = wsdl.contains("<xsd:import") ? get(url + "?xsd=1").body() : wsdl;

        assertTrue(wsdl.contains("<fault") || wsdl.contains(":fault"));
        assertTrue(wsdl.contains("TransportistaFault") || xsd.contains("TransportistaFault"));
        assertTrue(wsdl.contains("codigo") || xsd.contains("codigo"));
    }

    // ------------------------------------------------------------------ SOAP

    @Test
    @DisplayName("cotizarEnvio por SOAP: respuesta con elemento resultado (tarifa, moneda, plazoHoras)")
    void cotizarPorSoap() throws Exception {
        HttpResponse<String> r = soap("cotizarEnvio",
                "<direccionOrigen>Dep 1</direccionOrigen><direccionDestino>Calle 123</direccionDestino>"
                        + "<cantidadObjetos>3</cantidadObjetos>");

        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("cotizarEnvioResponse"));
        assertEquals("2250.00", campo(r.body(), "tarifa"));
        assertEquals("ARS", campo(r.body(), "moneda"));
        assertEquals("48", campo(r.body(), "plazoHoras"));
    }

    @Test
    @DisplayName("altaEnvio por SOAP es idempotente: misma referencia -> mismo codigoEnvio")
    void altaIdempotentePorSoap() throws Exception {
        String cuerpo = "<referenciaExterna>CONTRATO-1</referenciaExterna><direccionOrigen>Dep</direccionOrigen>"
                + "<direccionDestino>Calle 1</direccionDestino><cantidadObjetos>1</cantidadObjetos>";

        String a = soap("altaEnvio", cuerpo).body();
        String b = soap("altaEnvio", cuerpo).body();
        String otro = soap("altaEnvio", cuerpo.replace("CONTRATO-1", "CONTRATO-2")).body();

        assertTrue(campo(a, "codigoEnvio").startsWith("ENV-"));
        assertEquals(campo(a, "codigoEnvio"), campo(b, "codigoEnvio"));
        assertNotEquals(campo(a, "codigoEnvio"), campo(otro, "codigoEnvio"));
        assertEquals("REGISTRADO", campo(a, "estado"));
    }

    @Test
    @DisplayName("Fault de negocio por SOAP: HTTP 500, faultcode y detalle con codigo y mensaje")
    void faultDeNegocioPorSoap() throws Exception {
        HttpResponse<String> r = soap("altaEnvio",
                "<referenciaExterna>CONTRATO-3</referenciaExterna><direccionOrigen>Dep</direccionOrigen>"
                        + "<direccionDestino>Calle 1</direccionDestino><cantidadObjetos>99</cantidadObjetos>");

        assertEquals(500, r.statusCode());
        assertTrue(r.body().contains("Fault"));
        assertEquals("CAPACIDAD_EXCEDIDA", campo(r.body(), "codigo"));
        assertTrue(campo(r.body(), "mensaje").contains("50"));
    }

    @Test
    @DisplayName("consultarEnvio inexistente: Fault ENVIO_INEXISTENTE")
    void consultaInexistente() throws Exception {
        HttpResponse<String> r = soap("consultarEnvio", "<codigoEnvio>ENV-NOPE</codigoEnvio>");

        assertEquals(500, r.statusCode());
        assertEquals("ENVIO_INEXISTENTE", campo(r.body(), "codigo"));
    }

    @Test
    @DisplayName("Falla tecnica ([ERROR]): Fault sin detalle de negocio (codigo)")
    void faultTecnico() throws Exception {
        HttpResponse<String> r = soap("cotizarEnvio",
                "<direccionOrigen>Dep</direccionOrigen><direccionDestino>Calle [ERROR]</direccionDestino>"
                        + "<cantidadObjetos>1</cantidadObjetos>");

        assertEquals(500, r.statusCode());
        assertTrue(r.body().contains("Fault"));
        assertEquals(null, campo(r.body(), "codigo"));
    }

    // ------------------------------------------------------------------ seguridad

    @Test
    @DisplayName("XXE: un request con DOCTYPE/entidad externa no es resuelto por el servidor")
    void xxeNoSeResuelve() throws Exception {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>"
                + "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:tns=\"" + NS
                + "\"><soapenv:Body><tns:consultarEnvio><codigoEnvio>&e;</codigoEnvio></tns:consultarEnvio>"
                + "</soapenv:Body></soapenv:Envelope>";

        HttpResponse<String> r = post(xxe);

        assertNotEquals(200, r.statusCode());
        assertFalse(r.body().contains("root:"));
    }
}
