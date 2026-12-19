package com.example.DA2Back.Seguridad.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** Cuerpo de POST /auth/forgot-password. */
@Getter
@Setter
public class OlvidePasswordDTO {
    @NotBlank(message = "El correo es obligatorio")
    @Email(message = "El correo no es válido")
    @Size(max = 254, message = "El correo es demasiado largo")
    private String email;

    /** Opcional; por defecto EMAIL. */
    @Pattern(regexp = "^[A-Za-z_]{0,32}$", message = "El método de recuperación no es válido")
    private String metodo;

    @JsonAnySetter
    public void rechazarCampo(String campo, Object valor) {
        throw new IllegalArgumentException("La solicitud contiene campos no permitidos");
    }
}