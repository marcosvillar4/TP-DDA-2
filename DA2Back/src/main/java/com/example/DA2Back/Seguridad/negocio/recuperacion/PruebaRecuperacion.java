package com.example.DA2Back.Seguridad.negocio.recuperacion;

/**
 * Lo que presenta el usuario para demostrar que es dueño de la cuenta.
 *
 * @param email   solo lo usan los métodos que no pueden deducir el usuario del secreto
 *                (p. ej. un código corto de SMS). El método EMAIL lo ignora.
 * @param secreto token o código recibido por el canal del método.
 */
public record PruebaRecuperacion(String email, String secreto) {

    /** Evita que el secreto termine en logs. */
    @Override
    public String toString() {
        return "PruebaRecuperacion[***]";
    }
}
