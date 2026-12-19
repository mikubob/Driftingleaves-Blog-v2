package com.xuan.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 长度按 Unicode 字符算，能不能传 null 由其他规则决定。
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = TextLength.Validator.class)
public @interface TextLength {

    /**
     * 最少字符数，按 Unicode 码点计数。
     *
     * @return 允许的最少码点数
     */
    int min() default 0;

    /**
     * 最多字符数，按 Unicode 码点计数。
     *
     * @return 允许的最多码点数
     */
    int max();

    /**
     * 文本长度校验失败时的提示。
     *
     * @return 校验失败时的消息模板
     */
    String message() default "{validation.textLength}";

    /**
     * 指定在哪些校验组检查文本长度。
     *
     * @return 适用的校验组
     */
    Class<?>[] groups() default {};

    /**
     * 为文本长度校验失败附加自定义信息。
     *
     * @return 约束附加信息类型
     */
    Class<? extends Payload>[] payload() default {};

    /**
     * 按 Unicode 字符计数，避免一个表情被 UTF-16 算成两个字符。
     */
    class Validator implements ConstraintValidator<TextLength, String> {

        /** 最少允许的 Unicode 码点数。 */
        private int min;
        /** 最多允许的 Unicode 码点数。 */
        private int max;

        /**
         * 保存字段声明的最小和最大字符数。
         *
         * @param constraint 字段声明的长度约束
         */
        @Override
        public void initialize(TextLength constraint) {
            min = constraint.min();
            max = constraint.max();
        }

        /**
         * 按 Unicode 码点检查长度，null 留给单独的必填校验。
         *
         * @param value 待校验的文本
         * @param context 约束校验上下文
         * @return 是否满足约束，null 交由必填校验处理
         */
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            // 1. 这里只查长度，是否必填交给单独的校验。
            if (value == null) {
                return true;
            }

            // 2. 按 Unicode 码点计数，表情这类字符也和数据库按同样方式计算。
            int length = value.codePointCount(0, value.length());
            return length >= min && length <= max;
        }
    }
}
