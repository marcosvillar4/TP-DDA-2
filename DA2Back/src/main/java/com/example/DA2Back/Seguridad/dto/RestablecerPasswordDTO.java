package com.example.DA2Back.Seguridad.dto;

import com.example.DA2Back.Seguridad.validacion.PasswordNueva;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** Cuerpo de POST /auth/reset-password. Sin toString: no filtra token ni contraseñas a logs. */
@Getter
@Setter
public class RestablecerPasswordDTO {
    /** Opcional; por defecto EMAIL. */
    @Pattern(regexp = "^[A-Za-z_]{0,32}$", message = "El método de recuperación no es válido")
    private String metodo;

    /** Opcional: solo lo piden los métodos que no pueden deducir el usuario del token (p. ej. código SMS). */
    @Email(message = "El correo no es válido")
    @Size(max = 254, message = "El correo es demasiado largo")
    private String email;

    /** Token o código recibido por el canal del método. */
    @NotBlank(message = "El enlace es obligatorio")
    @Size(max = 128, message = "El enlace no es válido")
    private String token;

    @PasswordNueva
    private String passwordNuevo;

    @NotNull(message = "La confirmación es obligatoria")
    private String confirmacionPassword;

    @JsonAnySetter
    public void rechazarCampo(String campo, Object valor) {
        throw new IllegalArgumentException("La solicitud contiene campos no permitidos");
    }
}