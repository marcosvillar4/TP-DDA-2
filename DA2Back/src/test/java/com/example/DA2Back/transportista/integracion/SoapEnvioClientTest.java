package com.example.DA2Back.transportista.integracion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.DA2Back.transportista.integracion.SoapEnvioClient.SoapFaultException;

class SoapEnvioClientTest {

    private static final String NS = "http://transportista.legado.example/envios";

    private static byte[] env(String body) {
        return ("<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"><S:Body>" + body
                + "</S:Body></S:Envelope>").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("sobre(): arma Envelope SOAP 1.1 con namespace del contrato y parametros en orden")
    void sobreBienFormado() {
        LinkedHashMap<String, String> p = new LinkedHashMap<>();
        p.put("referenciaExterna", "PED-1");
        p.put("cantidadObjetos", "3");

        String xml = SoapEnvioClient.sobre("altaEnvio", p);

        assertTrue(xml.contains("xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\""));
        assertTrue(xml.contains("xmlns:tns=\"" + NS + "\""));
        assertTrue(xml.contains("<tns:altaEnvio><referenciaExterna>PED-1</referenciaExterna>"
                + "<cantidadObjetos>3</cantidadObjetos></tns:altaEnvio>"));
    }

    @Test
    @DisplayName("sobre(): escapa caracteres XML (no permite inyectar elementos)")
    void sobreEscapaXml() {
        LinkedHashMap<String, String> p = new LinkedHashMap<>();
        p.put("direccionDestino", "A&B <script>\"x\" 'y'</script>");

        String xml = SoapEnvioClient.sobre("cotizarEnvio", p);

        assertTrue(xml.contains("A&amp;B &lt;script&gt;&quot;x&quot; &apos;y&apos;&lt;/script&gt;"));
        assertFalse(xml.contains("<script>"));
    }

    @Test
    @DisplayName("sobre(): un parametro null viaja como elemento vacio")
    void sobreParametroNull() {
        LinkedHashMap<String, String> p = new LinkedHashMap<>();
        p.put("direccionOrigen", null);
        assertTrue(SoapEnvioClient.sobre("altaEnvio", p).contains("<direccionOrigen></direccionOrigen>"));
    }

    @Test
    @DisplayName("interpretar(): devuelve los campos del elemento resultado")
    void respuestaOk() throws Exception {
        Map<String, String> campos = SoapEnvioClient.interpretar(env(
                "<ns2:altaEnvioResponse xmlns:ns2=\"" + NS + "\"><resultado>"
                        + "<codigoEnvio>ENV-1</codigoEnvio><estado>REGISTRADO</estado></resultado>"
                        + "</ns2:altaEnvioResponse>"));

        assertEquals(2, campos.size());
        assertEquals("ENV-1", campos.get("codigoEnvio"));
        assertEquals("REGISTRADO", campos.get("estado"));
    }

    @Test
    @DisplayName("interpretar(): Fault con detalle de negocio -> no tecnico, con codigo y mensaje")
    void faultDeNegocio() {
        SoapFaultException f = assertThrows(SoapFaultException.class, () -> SoapEnvioClient.interpretar(env(
                "<S:Fault><faultcode>S:Server</faultcode><faultstring>generico</faultstring><detail>"
                        + "<ns2:TransportistaFault xmlns:ns2=\"" + NS + "\"><codigo>CAPACIDAD_EXCEDIDA</codigo>"
                        + "<mensaje>Maximo 50</mensaje></ns2:TransportistaFault></detail></S:Fault>")));

        assertFalse(f.esTecnico());
        assertEquals("CAPACIDAD_EXCEDIDA", f.codigo());
        assertEquals("Maximo 50", f.mensaje());
    }

    @Test
    @DisplayName("interpretar(): Fault sin detalle -> tecnico, usa faultstring")
    void faultTecnico() {
        SoapFaultException f = assertThrows(SoapFaultException.class, () -> SoapEnvioClient.interpretar(env(
                "<S:Fault><faultcode>S:Server</faultcode><faultstring>boom</faultstring></S:Fault>")));

        assertTrue(f.esTecnico());
        assertEquals("boom", f.mensaje());
    }

    @Test
    @DisplayName("interpretar(): rechaza DOCTYPE (XXE) sin resolver entidades externas")
    void rechazaXxe() {
        byte[] xxe = ("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>"
                + "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"><S:Body>&e;</S:Body></S:Envelope>")
                .getBytes(StandardCharsets.UTF_8);

        IOException ex = assertThrows(IOException.class, () -> SoapEnvioClient.interpretar(xxe));
        assertEquals("Respuesta SOAP ilegible", ex.getMessage());
    }

    @Test
    @DisplayName("interpretar(): XML mal formado -> IOException")
    void xmlInvalido() {
        assertThrows(IOException.class, () -> SoapEnvioClient.interpretar("no es xml".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("interpretar(): Body vacio -> IOException")
    void bodyVacio() {
        IOException ex = assertThrows(IOException.class, () -> SoapEnvioClient.interpretar(env("")));
        assertEquals("Respuesta SOAP sin Body", ex.getMessage());
    }

    @Test
    @DisplayName("interpretar(): respuesta sin elemento resultado -> IOException")
    void sinResultado() {
        IOException ex = assertThrows(IOException.class, () -> SoapEnvioClient.interpretar(
                env("<ns2:altaEnvioResponse xmlns:ns2=\"" + NS + "\"/>")));
        assertEquals("Respuesta SOAP sin elemento resultado", ex.getMessage());
    }

    @Test
    @DisplayName("interpretar(): documento sin Body -> IOException")
    void sinBody() {
        assertThrows(IOException.class, () -> SoapEnvioClient.interpretar(
                "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"/>".getBytes(StandardCharsets.UTF_8)));
    }
}
