package com.xuan.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 邮件配置，未覆盖的地址使用 SMTP 用户名和博客基址。 */
@Data
@ConfigurationProperties("app.mail")
public class MailProperties {

    private boolean enabled = true;
    private String from;
    private String fromName = "DriftingLeaves";
    private String confirmUrl;
    private String unsubscribeUrl;
}
