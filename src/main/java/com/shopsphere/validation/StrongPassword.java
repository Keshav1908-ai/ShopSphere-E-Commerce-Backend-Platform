package com.shopsphere.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Password policy: 8-72 characters (72 is BCrypt's input limit) containing at least one
 * upper-case letter, one lower-case letter, one digit and one special character.
 */
@Documented
@Constraint(validatedBy = StrongPasswordValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface StrongPassword {

    String message() default "must be 8-72 characters and contain upper-case, lower-case, digit and special characters";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
