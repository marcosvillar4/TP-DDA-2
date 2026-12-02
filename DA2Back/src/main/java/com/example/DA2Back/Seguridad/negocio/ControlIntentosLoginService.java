package com.example.DA2Back.Seguridad.negocio;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.Seguridad.excepcion.TransicionInvalidaException;
import com.example.DA2Back.Seguridad.negocio.State.ResolverEstadoUsuario;
import com.example.DA2Back.notificacion.negocio.NotificacionService;

import lombok.RequiredArgsConstructor;

/**
 * Componente STATEFUL de la capa de Negocio de Seguridad.
 *
 * A diferencia de los demas @Service del sistema (stateless: no guardan
 * datos propios entre requests, solo consultan/actualizan la base), esta
 * clase mantiene en MEMORIA, mientras el proceso del backend esta vivo,
 * la cantidad de intentos de login fallidos por email.
 *
 * No persiste este contador en la base de datos: es un estado efimero,
 * propio de esta instancia del backend, que se pierde si la aplicacion
 * se reinicia. Al superar el umbral definido, delega el bloqueo real de
 * la cuenta en el patron State ya existente sobre Usuario
 * (IEstadoUsuario / ResolverEstadoUsuario), reutilizando esa logica de
 * negocio en lugar de duplicarla.
 */
@Component
@RequiredArgsConstructor
public class ControlIntentosLoginService {

    private static final Logger log = LoggerFactory.getLogger(ControlIntentosLoginService.class);

    /** SEC-W01: intentos fallidos consecutivos tras los cuales se bloquea la cuenta (default 5). */
    @Value("${security.login.max-intentos-fallidos:5}")
    private int maxIntentosFallidos = 5;

    /** B3: ventana de espera en segundos informada en Retry-After al alcanzar el límite (default 900 = 15 min). */
    @Value("${security.login.retry-after-seconds:900}")
    private long retryAfterSeconds = 900L;

    /**
     * Estado en memoria del componente: email normalizado -> cantidad de
     * intentos fallidos consecutivos. Es la razon por la que este
     * componente es "stateful" (mantiene datos propios entre llamadas).
     */
    private final ConcurrentHashMap<String, AtomicInteger> intentosFallidosPorEmail = new ConcurrentHashMap<>();

    private final UsuarioRepository usuarioRepository;
    private final ResolverEstadoUsuario resolverEstadoUsuario;
    private final NotificacionService notificacionService;
    private final BloqueoCredencialesService bloqueoCredenciales;

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    /**
     * Registra un intento de login fallido para el email dado.
     * Si se alcanza el umbral maximo, bloquea la cuenta automaticamente.
     */
    @org.springframework.transaction.annotation.Transactional
    public boolean registrarIntentoFallido(String email) {
        String clave = normalizar(email);

        int intentos = intentosFallidosPorEmail
                .computeIfAbsent(clave, e -> new AtomicInteger(0))
                .incrementAndGet();

        log.info("Intento de login fallido para '{}' ({}/{})", enmascararEmail(clave), intentos, maxIntentosFallidos);

        if (intentos >= maxIntentosFallidos) {
            bloquearCuenta(clave);
            intentosFallidosPorEmail.remove(clave);
            return true; // Just blocked
        }
        return false;
    }

    /**
     * Resetea el contador de intentos fallidos tras un login exitoso.
     */
    public void registrarLoginExitoso(String email) {
        intentosFallidosPorEmail.remove(normalizar(email));
    }

    /**
     * Consulta utilitaria: cuantos intentos fallidos consecutivos
     * acumula actualmente el email dado (0 si no tiene ninguno).
     */
    public int obtenerIntentosFallidos(String email) {
        AtomicInteger contador = intentosFallidosPorEmail.get(normalizar(email));
        return contador != null ? contador.get() : 0;
    }

    private void bloquearCuenta(String email) {
        try {
            var usuario = bloqueoCredenciales.porEmail(email);
            try {
                resolverEstadoUsuario.resolver(usuario.getEstado()).bloquear(usuario);
                usuarioRepository.save(usuario);
                notificacionService.notificarActualizacionEstadoUsuario(usuario);
                log.warn("Usuario '{}' bloqueado automaticamente tras {} intentos fallidos de login",
                        enmascararEmail(email), maxIntentosFallidos);
            } catch (TransicionInvalidaException ex) {
                // La cuenta ya esta bloqueada, rechazada o en un estado que no
                // admite bloqueo (ej. EN_EVALUACION): no hay nada mas que hacer.
                log.info("No se pudo bloquear automaticamente a '{}': {}",
                        enmascararEmail(email), ex.getMessage());
            }
        } catch (com.example.DA2Back.Seguridad.excepcion.RecursoNoEncontradoException ex) {
            // No crear cuentas ni revelar si el correo existe.
        }
    }

    private String normalizar(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    /**
     * B9: enmascara el email antes de escribirlo en logs para no exponer PII en texto plano.
     */
    public static String enmascararEmail(String email) {
        if (email == null || email.isBlank()) {
            return "***";
        }
        String limpio = email.trim();
        int at = limpio.indexOf('@');
        if (at <= 0 || at == limpio.length() - 1) {
            return "***";
        }
        return limpio.charAt(0) + "***" + limpio.substring(at);
    }
}
