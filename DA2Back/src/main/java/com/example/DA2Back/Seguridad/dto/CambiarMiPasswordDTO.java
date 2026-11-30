package com.example.DA2Back.Seguridad.dto;

import com.example.DA2Back.Seguridad.validacion.PasswordNueva;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

/** No incluye ID, no recorta contraseñas ni genera toString con secretos. */
@Getter
@Setter
public class CambiarMiPasswordDTO {
    @NotNull(message = "La contraseña actual es obligatoria")
    private String passwordActual;

    @PasswordNueva
    private String passwordNuevo;

    @NotNull(message = "La confirmación es obligatoria")
    private String confirmacionPassword;

    @JsonAnySetter
    public void rechazarCampo(String campo, Object valor) {
        throw new IllegalArgumentException("El cambio de contraseña contiene campos no permitidos");
    }
}
