package com.example.DA2Back.Seguridad.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;

/** PATCH parcial: ausente conserva el valor; null explicito o campo ajeno se rechaza. */
@Getter
public class ActualizarMiPerfilDTO {
    private static final String NOMBRE = "^[\\p{L}\\p{M}][\\p{L}\\p{M} '\u2019.\\-]*$";

    @Size(min = 1, max = 100, message = "Debe tener entre 1 y 100 caracteres")
    @Pattern(regexp = NOMBRE, message = "Usá letras, espacios, puntos, apóstrofes o guiones")
    private String nombre;

    @Size(min = 1, max = 100, message = "Debe tener entre 1 y 100 caracteres")
    @Pattern(regexp = NOMBRE, message = "Usá letras, espacios, puntos, apóstrofes o guiones")
    private String apellido;

    @Size(min = 7, max = 30, message = "Debe tener entre 7 y 30 caracteres")
    @Pattern(regexp = "^(?=(?:\\D*\\d){7,15}\\D*$)\\+?[0-9][0-9 ()-]*$",
            message = "Usá de 7 a 15 dígitos, con + inicial, espacios, paréntesis o guiones")
    private String telefono;

    @JsonSetter(nulls = Nulls.FAIL)
    public void setNombre(String valor) { nombre = valor.strip(); }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setApellido(String valor) { apellido = valor.strip(); }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setTelefono(String valor) { telefono = valor.strip(); }

    @JsonAnySetter
    public void rechazarCampo(String campo, Object valor) {
        throw new IllegalArgumentException("Solo se permiten nombre, apellido y telefono");
    }
}
