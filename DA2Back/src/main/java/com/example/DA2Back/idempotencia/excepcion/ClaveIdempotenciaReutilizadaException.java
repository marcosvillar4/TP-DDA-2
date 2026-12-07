package com.example.DA2Back.idempotencia.excepcion;

/**
 * La Idempotency-Key ya se uso con un cuerpo de solicitud distinto. Reutilizarla seria ambiguo
 * (¿es un reintento o una operacion nueva?), por eso se rechaza con 422 en lugar de adivinar.
 */
public class ClaveIdempotenciaReutilizadaException extends RuntimeException {
    public ClaveIdempotenciaReutilizadaException(String message) {
        super(message);
    }
}
