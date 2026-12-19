package com.xuan.config;

import com.xuan.validation.ValidationMessages;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;

/** 配置 Bean Validation 使用的中文消息。 */
@Configuration(proxyBeanMethods = false)
public class ValidationConfig {

    /** 加载通用和表单专用校验提示，数值及长度仍由校验器填入。 */
    @Bean
    public ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename(ValidationMessages.class.getName());
        return source;
    }
}
