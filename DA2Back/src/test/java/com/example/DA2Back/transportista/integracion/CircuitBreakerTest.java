package com.example.DA2Back.transportista.integracion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.DA2Back.transportista.integracion.CircuitBreaker.Estado;

class CircuitBreakerTest {

    private final AtomicLong reloj = new AtomicLong(1_000);
    private CircuitBreaker breaker;

    @BeforeEach
    void setUp() {
        breaker = new CircuitBreaker(3, 5_000, reloj::get);
    }

    @Test
    @DisplayName("Arranca CERRADO y permite llamadas")
    void arrancaCerrado() {
        assertEquals(Estado.CERRADO, breaker.estado());
        assertTrue(breaker.permitir());
    }

    @Test
    @DisplayName("Con menos fallas que el umbral sigue CERRADO")
    void bajoElUmbralSigueCerrado() {
        breaker.falla();
        breaker.falla();
        assertEquals(Estado.CERRADO, breaker.estado());
        assertTrue(breaker.permitir());
    }

    @Test
    @DisplayName("Abre exactamente al llegar al umbral y rechaza sin llamar")
    void abreAlLlegarAlUmbral() {
        breaker.falla();
        breaker.falla();
        breaker.falla();
        assertEquals(Estado.ABIERTO, breaker.estado());
        assertFalse(breaker.permitir());
    }

    @Test
    @DisplayName("Un exito intermedio reinicia el conteo de fallas consecutivas")
    void exitoReiniciaConteo() {
        breaker.falla();
        breaker.falla();
        breaker.exito();
        breaker.falla();
        breaker.falla();
        assertEquals(Estado.CERRADO, breaker.estado());
    }

    @Test
    @DisplayName("Antes de cumplirse el tiempo de apertura sigue rechazando")
    void abiertoRechazaAntesDelTiempo() {
        abrir();
        reloj.addAndGet(4_999);
        assertFalse(breaker.permitir());
        assertEquals(Estado.ABIERTO, breaker.estado());
    }

    @Test
    @DisplayName("Cumplido el tiempo pasa a SEMI_ABIERTO y deja pasar una sola sonda")
    void semiAbiertoUnaSolaSonda() {
        abrir();
        reloj.addAndGet(5_000);
        assertTrue(breaker.permitir());
        assertEquals(Estado.SEMI_ABIERTO, breaker.estado());
        assertFalse(breaker.permitir());
    }

    @Test
    @DisplayName("Sonda exitosa cierra el circuito")
    void sondaExitosaCierra() {
        abrir();
        reloj.addAndGet(5_000);
        breaker.permitir();
        breaker.exito();
        assertEquals(Estado.CERRADO, breaker.estado());
        assertTrue(breaker.permitir());
    }

    @Test
    @DisplayName("Sonda fallida reabre el circuito y reinicia el tiempo de espera")
    void sondaFallidaReabre() {
        abrir();
        reloj.addAndGet(5_000);
        breaker.permitir();
        breaker.falla();
        assertEquals(Estado.ABIERTO, breaker.estado());
        reloj.addAndGet(4_999);
        assertFalse(breaker.permitir());
        reloj.addAndGet(1);
        assertTrue(breaker.permitir());
    }

    private void abrir() {
        breaker.falla();
        breaker.falla();
        breaker.falla();
    }
}
