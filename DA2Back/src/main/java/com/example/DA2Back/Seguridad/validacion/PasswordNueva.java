package com.example.DA2Back.Seguridad.validacion;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.*;

@Documented
@Constraint(validatedBy = PasswordNuevaValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface PasswordNueva {
    String message() default PoliticaPasswordNueva.MENSAJE;
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
