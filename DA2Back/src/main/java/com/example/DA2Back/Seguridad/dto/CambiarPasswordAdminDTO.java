package com.example.DA2Back.Seguridad.dto;

import com.example.DA2Back.Seguridad.validacion.PasswordNueva;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CambiarPasswordAdminDTO {
    @PasswordNueva
    private String passwordNuevo;
}
