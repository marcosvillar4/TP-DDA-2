package com.example.DA2Back.Seguridad.negocio;

import com.example.DA2Back.Seguridad.excepcion.DemasiadosIntentosException;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/** Limita solicitudes del usuario, sin cambiar su estado ni enviar notificaciones.
 * Memoria acotada por instancia: se pierde al reiniciar; no es un limite distribuido.
 */
@Component
public class LimiteCambioPassword {
    private record Ventana(long inicio, int cantidad) { }
    private final Map<Long, Ventana> ventanas = new HashMap<>();
    private final Clock reloj;
    @Value("${security.password-change.max-intentos:5}") private int maxIntentos = 5;
    @Value("${security.password-change.ventana-segundos:900}") private long segundos = 900;
    private static final int MAX_USUARIOS = 10_000;

    public LimiteCambioPassword() { this(Clock.systemUTC()); }
    LimiteCambioPassword(Clock reloj) { this.reloj = reloj; }

    @PostConstruct
    void validar() {
        if (maxIntentos < 1 || segundos < 1 || segundos > 86400) {
            throw new IllegalArgumentException("Configuración inválida del límite de cambio de contraseña");
        }
    }

    public synchronized void registrar(Long usuarioId) {
        long ahora = reloj.millis();
        long duracion = segundos * 1000;
        ventanas.entrySet().removeIf(e -> ahora - e.getValue().inicio() >= duracion);
        Ventana actual = ventanas.get(usuarioId);
        if (actual == null && ventanas.size() >= MAX_USUARIOS) throw limite(segundos);
        if (actual != null && actual.cantidad() >= maxIntentos) {
            throw limite(Math.max(1, (duracion - (ahora - actual.inicio()) + 999) / 1000));
        }
        ventanas.put(usuarioId, actual == null ? new Ventana(ahora, 1)
                : new Ventana(actual.inicio(), actual.cantidad() + 1));
    }

    private DemasiadosIntentosException limite(long espera) {
        return new DemasiadosIntentosException("Demasiados intentos de cambio de contraseña. Intentá más tarde.", espera);
    }
}
