package com.example.DA2Back.Seguridad.negocio.recuperacion;

import java.util.Optional;

import com.example.DA2Back.Seguridad.dato.Usuario;

/**
 * Un método para recuperar la contraseña (Strategy).
 *
 * Para agregar uno nuevo (SMS, pregunta secreta, TOTP...) alcanza con crear una clase
 * {@code @Component} que implemente esta interfaz: RecuperacionPasswordService las
 * descubre solas y la API ya la acepta con {@code "metodo": "<id()>"}.
 */
public interface MetodoRecuperacion {

    /** Identificador estable que usa la API (p. ej. "EMAIL"). No distingue mayúsculas. */
    String id();

    /** Si el método puede usarse con este usuario (p. ej. SMS exige teléfono). Por defecto, sí. */
    default boolean aplicaA(Usuario usuario) {
        return true;
    }

    /**
     * Inicia el desafío: envía el enlace, el código, etc. Solo se invoca con cuentas activas
     * (VALIDADO). Cada método decide su propio anti-spam. No debe revelar si algo falló.
     */
    void iniciar(Usuario usuario);

    /**
     * Valida la prueba y la CONSUME (un solo uso).
     *
     * @return el id del usuario que la superó, o vacío si es inválida, vencida o ya usada.
     */
    Optional<Long> verificar(PruebaRecuperacion prueba);
}