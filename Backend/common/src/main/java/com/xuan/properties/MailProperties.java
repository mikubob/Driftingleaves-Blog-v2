package com.xuan.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 邮件服务配置属性类 - 绑定 app.mail 前缀的发件人信息与订阅确认/退订链接覆盖配置
 * 未显式配置发件邮箱或订阅链接时，业务层会回退使用 SMTP 用户名与公开博客站点基址。
 */
@Data
@ConfigurationProperties("app.mail")
public class MailProperties {

    /**
     * 是否启用邮件发送功能开关
     */
    private boolean enabled = true;

    /**
     * 发件人邮箱地址（留空时默认回退使用 SMTP 登录账号）
     */
    private String from;

    /**
     * 邮件头展示的发件人昵称（默认 DriftingLeaves）
     */
    private String fromName = "DriftingLeaves";

    /**
     * 邮件订阅确认页自定义地址（留空时由公开站点配置拼接）
     */
    private String confirmUrl;

    /**
     * 邮件订阅退订页自定义地址（留空时由公开站点配置拼接）
     */
    private String unsubscribeUrl;
}
