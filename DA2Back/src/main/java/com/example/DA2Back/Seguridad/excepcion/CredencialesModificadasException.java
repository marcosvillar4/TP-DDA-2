package com.example.DA2Back.Seguridad.excepcion;

/** Credencial ya verificada que cambio antes de emitir la sesion: reautenticar, no sumar SEC-W01. */
public class CredencialesModificadasException extends CredencialesInvalidasException {
    public CredencialesModificadasException() {
        super("Las credenciales cambiaron durante la autenticación. Iniciá sesión nuevamente.");
    }
}
