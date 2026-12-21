package com.xuan.config;

import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.LinkQueryDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.dto.MessageAdminQueryDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.dto.PasswordSetDTO;
import com.xuan.handler.GlobalExceptionHandler;
import com.xuan.result.Result;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/** 验证请求约束、中文提示和字段错误响应。 */
class ValidationMessagesTest {

    /** 只加载实际的消息源和校验器，避免初始化无关的 Redis 会话和线程池。 */
    private static AnnotationConfigApplicationContext validationContext() {
        var context = new AnnotationConfigApplicationContext();
        context.registerBean("messageSource", ResourceBundleMessageSource.class, new WebMvcConfiguration(null, null)::messageSource);
        context.register(ValidationAutoConfiguration.class);
        context.refresh();
        return context;
    }

    /** 检查后台根节点筛选及友链来源，只允许当前支持的值。 */
    @Test
    void validatesDiscussionAndLinkFilters() {
        try (var context = validationContext()) {
            Validator validator = context.getBean(Validator.class);
            for (Class<?> type : List.of(CommentAdminQueryDTO.class, MessageAdminQueryDTO.class)) {
                assertEquals(0, validator.validateValue(type, "parentId", null).size());
                assertEquals(0, validator.validateValue(type, "parentId", "0").size());
                assertEquals(1, validator.validateValue(type, "parentId", "12").size());
            }
            assertEquals(0, validator.validateValue(LinkQueryDTO.class, "source", "APPLICATION").size());
            assertEquals(0, validator.validateValue(LinkQueryDTO.class, "source", "ADMIN").size());
            assertEquals(1, validator.validateValue(LinkQueryDTO.class, "source", "UNKNOWN").size());
        }
    }

    /** 校验 Boot 自动装配的校验器，覆盖默认提示、插值和其他约束的回退。 */
    @Test
    void interpolatesDefaultMessagesForDifferentRequestLocales() {
        Map<String, String> expected = Map.of(
                "required", "不能为空，请填写或选择",
                "text", "不能为空或只填写空格",
                "email", "请输入有效的邮箱地址",
                "size", "长度或数量应在 2 到 4 之间",
                "minimum", "不能小于 5",
                "maximum", "不能大于 7",
                "decimalMinimum", "不能小于 1.25",
                "decimalMaximum", "不能大于 9.50",
                "pattern", "格式不正确，请按页面说明填写",
                "confirmed", "请检查填写内容后重新提交");
        LocaleContext previousLocale = LocaleContextHolder.getLocaleContext();
        try (AnnotationConfigApplicationContext context = validationContext()) {
            Validator validator = context.getBean(Validator.class);
            for (Locale locale : new Locale[] {Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH}) {
                LocaleContextHolder.setLocale(locale);
                Map<String, String> messages = new HashMap<>();
                for (ConstraintViolation<InvalidInputs> violation : validator.validate(new InvalidInputs())) {
                    messages.put(violation.getPropertyPath().toString(), violation.getMessage());
                }
                assertEquals(expected, messages, locale.toLanguageTag());
            }
            assertEquals("must be greater than 0", validator.validate(new OtherInputs()).iterator().next().getMessage());
        } finally {
            LocaleContextHolder.setLocaleContext(previousLocale);
        }
    }

    /** 校验真实请求模型的中文提示，并检查响应仍带原字段名。 */
    @Test
    void resolvesDtoMessagesWithoutChangingErrorFields() {
        try (AnnotationConfigApplicationContext context = validationContext()) {
            Validator validator = context.getBean(Validator.class);
            PasswordSetDTO password = new PasswordSetDTO();
            password.setNewPassword("short");

            ResponseEntity<Result<Void>> response = new GlobalExceptionHandler(mock(RateLimitConfiguration.class)).invalid(
                    new ConstraintViolationException(validator.validate(password)));
            assertEquals(400, response.getStatusCode().value());
            Result<Void> body = response.getBody();
            assertEquals("VALIDATION_ERROR", body.code());
            assertEquals("newPassword", body.errors().getFirst().field());
            assertEquals("新密码：请填写 8 至 64 个字符，密码总长不能超过 72 字节。使用汉字或表情时请适当缩短。", body.msg());

            ManualOrderDTO order = new ManualOrderDTO();
            order.setIds(List.of());
            assertEquals("请至少填写或选择一项", validator.validate(order).iterator().next().getMessage());

            MusicWriteDTO music = new MusicWriteDTO();
            music.setDurationSeconds(new BigDecimal("1.5"));
            assertEquals("整数部分最多 10 位，小数部分最多 0 位",
                    validator.validateProperty(music, "durationSeconds").iterator().next().getMessage());
        }
    }

    /** 覆盖已配置中文提示的无效输入。 */
    private record InvalidInputs(
            @NotNull String required,
            @NotBlank String text,
            @Email String email,
            @Size(min = 2, max = 4) String size,
            @Min(5) int minimum,
            @Max(7) int maximum,
            @DecimalMin("1.25") String decimalMinimum,
            @DecimalMax("9.50") String decimalMaximum,
            @Pattern(regexp = "[a-z]+") String pattern,
            @AssertTrue boolean confirmed) {

        private InvalidInputs() {
            this(null, " ", "invalid", "x", 4, 8, "1.24", "9.51", "1", false);
        }
    }

    /** 检查未配置的约束仍使用默认提示。 */
    private record OtherInputs(@Positive int count) {

        private OtherInputs() {
            this(0);
        }
    }
}
