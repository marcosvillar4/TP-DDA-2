package com.example.DA2Back.transportista.integracion;

import java.util.function.LongSupplier;

/**
 * Circuit Breaker minimo (ADR-002). CERRADO -> ABIERTO tras {@code umbral} fallas consecutivas;
 * ABIERTO rechaza sin llamar; pasado {@code aperturaMs} deja pasar UNA sonda (SEMI_ABIERTO).
 */
public final class CircuitBreaker {

    public enum Estado { CERRADO, ABIERTO, SEMI_ABIERTO }

    private final int umbral;
    private final long aperturaMs;
    private final LongSupplier reloj;

    private Estado estado = Estado.CERRADO;
    private int fallas;
    private long abiertoDesde;
    private boolean sondaEnCurso;

    public CircuitBreaker(int umbral, long aperturaMs) {
        this(umbral, aperturaMs, System::currentTimeMillis);
    }

    CircuitBreaker(int umbral, long aperturaMs, LongSupplier reloj) {
        this.umbral = umbral;
        this.aperturaMs = aperturaMs;
        this.reloj = reloj;
    }

    public synchronized boolean permitir() {
        switch (estado) {
            case ABIERTO:
                if (reloj.getAsLong() - abiertoDesde >= aperturaMs) {
                    estado = Estado.SEMI_ABIERTO;
                    sondaEnCurso = true;
                    return true;
                }
                return false;
            case SEMI_ABIERTO:
                if (sondaEnCurso) return false;
                sondaEnCurso = true;
                return true;
            default:
                return true;
        }
    }

    public synchronized void exito() {
        estado = Estado.CERRADO;
        fallas = 0;
        sondaEnCurso = false;
    }

    public synchronized void falla() {
        sondaEnCurso = false;
        fallas++;
        if (estado == Estado.SEMI_ABIERTO || fallas >= umbral) {
            estado = Estado.ABIERTO;
            abiertoDesde = reloj.getAsLong();
        }
    }

    public synchronized Estado estado() {
        return estado;
    }
}
