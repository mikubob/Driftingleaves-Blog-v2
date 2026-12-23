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

/**
 * 校验文案配置测试类 - 验证参数校验约束、中文提示插值与异常响应字段映射行为
 * 覆盖后台筛选参数约束、中英文区域下的统一中文默认提示插值，以及真实 DTO 与全局异常处理器联动输出等场景
 */
class ValidationMessagesTest {

    /**
     * 仅注册消息源与校验自动装配 Bean 构建轻量容器，避免拉起无关中间件组件
     *
     * @return 已刷新的轻量 Spring 应用上下文
     */
    private static AnnotationConfigApplicationContext validationContext() {
        var context = new AnnotationConfigApplicationContext();
        context.registerBean("messageSource", ResourceBundleMessageSource.class, new WebMvcConfiguration(null, null)::messageSource);
        context.register(ValidationAutoConfiguration.class);
        context.refresh();
        return context;
    }

    /**
     * 验证后台评论、留言根节点筛选条件及友链来源枚举仅放行受支持取值
     */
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

    /**
     * 验证不同请求 Locale 下内置约束均按统一中文文案插值，未定制约束回退默认英文提示
     */
    @Test
    void interpolatesDefaultMessagesForDifferentRequestLocales() {
        // 1. 定义各内置约束对应的预期中文提示映射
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

        // 2. 分别在简体中文和英文 Locale 下校验无效输入，并在退出时恢复原线程 Locale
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

            // 3. 验证未定制文案的 @Positive 约束保持默认英文回退提示
            assertEquals("must be greater than 0", validator.validate(new OtherInputs()).iterator().next().getMessage());
        } finally {
            LocaleContextHolder.setLocaleContext(previousLocale);
        }
    }

    /**
     * 验证真实业务 DTO 的中文校验文案，并确认异常响应仍保留原始英文属性字段名
     */
    @Test
    void resolvesDtoMessagesWithoutChangingErrorFields() {
        try (AnnotationConfigApplicationContext context = validationContext()) {
            Validator validator = context.getBean(Validator.class);

            // 1. 校验密码设置 DTO 经 GlobalExceptionHandler 转换后的错误码、字段名与中文文案
            PasswordSetDTO password = new PasswordSetDTO();
            password.setNewPassword("short");

            ResponseEntity<Result<Void>> response = new GlobalExceptionHandler(mock(RateLimitConfiguration.class)).invalid(
                    new ConstraintViolationException(validator.validate(password)));
            assertEquals(400, response.getStatusCode().value());
            Result<Void> body = response.getBody();
            assertEquals("VALIDATION_ERROR", body.code());
            assertEquals("newPassword", body.errors().getFirst().field());
            assertEquals("新密码：请填写 8 至 64 个字符，密码总长不能超过 72 字节。使用汉字或表情时请适当缩短。", body.msg());

            // 2. 校验手动排序空集合与音乐时长小数位约束的中文提示文案
            ManualOrderDTO order = new ManualOrderDTO();
            order.setIds(List.of());
            assertEquals("请至少填写或选择一项", validator.validate(order).iterator().next().getMessage());

            MusicWriteDTO music = new MusicWriteDTO();
            music.setDurationSeconds(new BigDecimal("1.5"));
            assertEquals("整数部分最多 10 位，小数部分最多 0 位",
                    validator.validateProperty(music, "durationSeconds").iterator().next().getMessage());
        }
    }

    /**
     * 覆盖全部已配置中文提示的约束注解测试模型
     */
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

    /**
     * 用于校验未配置自定义中文提示的约束仍沿用框架默认文案的测试模型
     */
    private record OtherInputs(@Positive int count) {

        private OtherInputs() {
            this(0);
        }
    }
}
