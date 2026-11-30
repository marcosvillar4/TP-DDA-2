package com.example.DA2Back.Seguridad.validacion;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class PasswordNuevaValidator implements ConstraintValidator<PasswordNueva, String> {
    @Override
    public boolean isValid(String valor, ConstraintValidatorContext context) {
        return PoliticaPasswordNueva.esValida(valor);
    }
}
