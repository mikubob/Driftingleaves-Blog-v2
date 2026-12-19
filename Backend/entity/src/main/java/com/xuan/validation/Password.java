package com.xuan.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/**
 * 密码按 Unicode 字符计数，不去空白、不截断，还要满足 BCrypt 的字节限制。
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = Password.Validator.class)
public @interface Password {

    /**
     * 密码长度或字节数校验失败时的提示。
     *
     * @return 校验失败时的消息模板
     */
    String message() default "{validation.password}";

    /**
     * 指定在哪些校验组检查密码。
     *
     * @return 适用的校验组
     */
    Class<?>[] groups() default {};

    /**
     * 为密码校验失败附加自定义信息。
     *
     * @return 约束附加信息类型
     */
    Class<? extends Payload>[] payload() default {};

    /**
     * 检查完整密码长度，超过 BCrypt 字节上限就拒绝，不能让它悄悄截断。
     */
    class Validator implements ConstraintValidator<Password, String> {

        /**
         * 同时检查 Unicode 字符数和 UTF-8 字节数，null 留给必填校验。
         *
         * @param value 待校验的原始密码
         * @param context 约束校验上下文
         * @return 是否满足约束，null 交由必填校验处理
         */
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            // 1. null 由字段的 @NotNull 检查，这里只检查密码长度。
            if (value == null) {
                return true;
            }

            // 2. 字符数和 UTF-8 字节数都要查，避免 BCrypt 悄悄截断密码。
            int length = value.codePointCount(0, value.length());
            return length >= 8 && length <= 64 && value.getBytes(StandardCharsets.UTF_8).length <= 72;
        }
    }
}
