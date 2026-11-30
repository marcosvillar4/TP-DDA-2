package com.example.DA2Back.transportista.integracion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Cliente SOAP 1.1 document/literal (wrapped) contra el WSDL del legado.
 * Contract-first del lado cliente: respeta namespace y operaciones del WSDL publicado.
 * Timeout efectivo por request; parser XML endurecido contra XXE (DTD deshabilitado).
 */
public final class SoapEnvioClient {

    static final String NS = "http://transportista.legado.example/envios";

    /** Fault SOAP. {@code tecnico}=true si no trae detalle de negocio (codigo). */
    public static final class SoapFaultException extends Exception {
        private final String codigo;
        private final boolean tecnico;

        SoapFaultException(String codigo, String mensaje, boolean tecnico) {
            super(mensaje);
            this.codigo = codigo;
            this.tecnico = tecnico;
        }

        public String codigo() { return codigo; }
        public String mensaje() { return getMessage(); }
        public boolean esTecnico() { return tecnico; }
    }

    private final URI endpoint;
    private final Duration timeout;
    private final HttpClient http;

    public SoapEnvioClient(String url, Duration conexion, Duration timeout) {
        this.endpoint = URI.create(url);
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(conexion).build();
    }

    /** Invoca una operacion y devuelve los campos del elemento {@code resultado} (nombre local -> texto). */
    public Map<String, String> invocar(String operacion, LinkedHashMap<String, String> parametros)
            throws IOException, InterruptedException, SoapFaultException {
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(timeout)
                .header("Content-Type", "text/xml; charset=utf-8")
                .header("SOAPAction", "\"\"")
                .POST(HttpRequest.BodyPublishers.ofString(sobre(operacion, parametros), StandardCharsets.UTF_8))
                .build();

        // Un Fault SOAP 1.1 viaja con HTTP 500: el body se interpreta igual.
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200 && response.statusCode() != 500) {
            throw new IOException("HTTP " + response.statusCode() + " del transportista");
        }
        return interpretar(response.body());
    }

    // ------------------------------------------------------------------ armado

    static String sobre(String operacion, Map<String, String> parametros) {
        StringBuilder sb = new StringBuilder(256)
                .append("<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\"")
                .append(" xmlns:tns=\"").append(NS).append("\">")
                .append("<soapenv:Header/><soapenv:Body><tns:").append(operacion).append('>');
        parametros.forEach((k, v) -> sb.append('<').append(k).append('>').append(escapar(v))
                .append("</").append(k).append('>'));
        return sb.append("</tns:").append(operacion).append("></soapenv:Body></soapenv:Envelope>").toString();
    }

    private static String escapar(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    // ------------------------------------------------------------- interpretacion

    static Map<String, String> interpretar(byte[] xml) throws IOException, SoapFaultException {
        Element envelope = parsear(xml);
        Element body = hijo(envelope, "Body");
        Element primero = body == null ? null : primerElemento(body);
        if (primero == null) throw new IOException("Respuesta SOAP sin Body");

        if ("Fault".equals(primero.getLocalName())) {
            String detalleCodigo = texto(descendiente(primero, "codigo"));
            String detalleMensaje = texto(descendiente(primero, "mensaje"));
            String faultString = texto(hijo(primero, "faultstring"));
            String mensaje = detalleMensaje != null ? detalleMensaje : faultString;
            throw new SoapFaultException(detalleCodigo, mensaje, detalleCodigo == null);
        }

        Element resultado = hijo(primero, "resultado");
        if (resultado == null) throw new IOException("Respuesta SOAP sin elemento resultado");
        Map<String, String> campos = new LinkedHashMap<>();
        for (Node n = resultado.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) campos.put(e.getLocalName(), e.getTextContent());
        }
        return campos;
    }

    private static Element parsear(byte[] xml) throws IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // anti-XXE
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
            return doc.getDocumentElement();
        } catch (Exception e) {
            throw new IOException("Respuesta SOAP ilegible", e);
        }
    }

    private static Element primerElemento(Element padre) {
        for (Node n = padre.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) return e;
        }
        return null;
    }

    private static Element hijo(Element padre, String nombreLocal) {
        for (Node n = padre.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && nombreLocal.equals(e.getLocalName())) return e;
        }
        return null;
    }

    private static Element descendiente(Element raiz, String nombreLocal) {
        var lista = raiz.getElementsByTagNameNS("*", nombreLocal);
        return lista.getLength() == 0 ? null : (Element) lista.item(0);
    }

    private static String texto(Element e) {
        if (e == null) return null;
        String t = e.getTextContent();
        return t == null || t.isBlank() ? null : t.trim();
    }
}
