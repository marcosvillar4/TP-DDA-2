package com.example.DA2Back.config;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cuerpo de error segun RFC 9457 (Problem Details for HTTP APIs), media type application/problem+json.
 *
 * Miembros estandar: type, title, status, detail, instance.
 * Miembros de extension (la RFC los permite): timestamp, error y message. Son los campos del formato
 * anterior de la API y se conservan para no romper a los clientes existentes (el frontend lee
 * "message"); "detail" y "message" llevan el mismo texto.
 */
public final class ProblemDetails {

    /** type por defecto cuando el problema no necesita mas semantica que el codigo HTTP (RFC 9457, 4.2.1). */
    public static final String TYPE_BLANK = "about:blank";
    public static final String TYPE_PRECONDICION_FALLIDA = "urn:logired:problem:precondition-failed";
    public static final String TYPE_IDEMPOTENCY_KEY_REUTILIZADA = "urn:logired:problem:idempotency-key-reuse";
    public static final String TYPE_CONFLICTO_CONCURRENCIA = "urn:logired:problem:concurrency-conflict";

    private ProblemDetails() {
    }

    public static Map<String, Object> cuerpo(int status, String titulo, String detalle, String type) {
        return cuerpo(status, titulo, detalle, type, instanciaActual());
    }

    public static Map<String, Object> cuerpo(int status, String titulo, String detalle,
                                             String type, String instancia) {
        String texto = detalle != null ? detalle : "Sin detalle";
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("type", type != null ? type : TYPE_BLANK);
        cuerpo.put("title", titulo);
        cuerpo.put("status", status);
        cuerpo.put("detail", texto);
        if (instancia != null) {
            cuerpo.put("instance", instancia);
        }
        // Extensiones de compatibilidad con el formato anterior.
        cuerpo.put("timestamp", Instant.now().toString());
        cuerpo.put("error", titulo);
        cuerpo.put("message", texto);
        return cuerpo;
    }

    /** Ruta del request en curso (sin query string: podria contener datos sensibles); null fuera de un request. */
    static String instanciaActual() {
        RequestAttributes atributos = RequestContextHolder.getRequestAttributes();
        if (atributos instanceof ServletRequestAttributes servlet) {
            return servlet.getRequest().getRequestURI();
        }
        return null;
    }

    /** Serializacion JSON minima para las respuestas que se escriben a mano en filtros (sin MVC). */
    public static String aJson(Map<String, Object> cuerpo) {
        StringBuilder json = new StringBuilder("{");
        boolean primero = true;
        for (Map.Entry<String, Object> entrada : cuerpo.entrySet()) {
            if (!primero) {
                json.append(',');
            }
            primero = false;
            json.append('"').append(escapar(entrada.getKey())).append("\":");
            Object valor = entrada.getValue();
            if (valor instanceof Number || valor instanceof Boolean) {
                json.append(valor);
            } else {
                json.append('"').append(escapar(String.valueOf(valor))).append('"');
            }
        }
        return json.append('}').toString();
    }

    private static String escapar(String texto) {
        StringBuilder salida = new StringBuilder(texto.length() + 8);
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            switch (c) {
                case '"' -> salida.append("\\\"");
                case '\\' -> salida.append("\\\\");
                case '\n' -> salida.append("\\n");
                case '\r' -> salida.append("\\r");
                case '\t' -> salida.append("\\t");
                default -> {
                    if (c < 0x20) {
                        salida.append(String.format("\\u%04x", (int) c));
                    } else {
                        salida.append(c);
                    }
                }
            }
        }
        return salida.toString();
    }
}
