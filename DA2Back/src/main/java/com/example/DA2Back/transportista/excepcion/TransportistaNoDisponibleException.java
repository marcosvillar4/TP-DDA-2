package com.example.DA2Back.transportista.excepcion;

/** Falla tecnica del transportista externo: timeout, red caida, Fault tecnico o circuito abierto. */
public class TransportistaNoDisponibleException extends RuntimeException {

    public TransportistaNoDisponibleException(String message) {
        super(message);
    }

    public TransportistaNoDisponibleException(String message, Throwable cause) {
        super(message, cause);
    }
}
