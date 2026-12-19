package com.xuan.support;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.MailProperties;
import com.xuan.utils.UrlUtils;
import jakarta.mail.MessagingException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/** 发送纯文本和 HTML 邮件，统一隐藏 SMTP 异常详情。 */
@Component
public class MailClient {

    private final MailProperties properties;
    private final ObjectProvider<JavaMailSender> senders;

    /** 启用时在启动阶段校验发件地址、连接和固定页面。 */
    public MailClient(MailProperties properties, ObjectProvider<JavaMailSender> senders) {
        if (properties.isEnabled()) {
            validateEnabledMail(properties, senders);
        }
        this.properties = properties;
        this.senders = senders;
    }

    /** SMTP 接受邮件后才返回成功。 */
    public void send(String to, String subject, String text, String html) {
        if (!properties.isEnabled()) {
            throw unavailable();
        }
        try {
            JavaMailSender sender = senders.getObject();
            MimeMessageHelper message = new MimeMessageHelper(
                    sender.createMimeMessage(), true, StandardCharsets.UTF_8.name());
            message.setFrom(properties.getFrom(), properties.getFromName());
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text, html);
            sender.send(message.getMimeMessage());
        } catch (MailException | MessagingException | UnsupportedEncodingException error) {
            throw unavailable();
        }
    }

    /**
     * 校验启用邮件时的必填配置。
     */
    private static void validateEnabledMail(MailProperties properties, ObjectProvider<JavaMailSender> senders) {
        boolean valid = isValidFixedPageUrl(properties.getConfirmUrl())
                && isValidFixedPageUrl(properties.getUnsubscribeUrl())
                && properties.getFrom() != null && !properties.getFrom().isBlank()
                && senders.getIfAvailable() != null;
        if (!valid) {
            throw new IllegalArgumentException("启用邮件须配置SMTP、发件地址与固定完成页");
        }
    }

    /**
     * 检查确认页/退订页地址是否合法且不带 query 或 fragment。
     */
    private static boolean isValidFixedPageUrl(String url) {
        if (url == null || !UrlUtils.valid(url)) {
            return false;
        }
        URI uri = URI.create(url);
        return uri.getRawQuery() == null && uri.getRawFragment() == null;
    }

    /**
     * 返回邮件服务不可用错误，不带发送异常详情。
     */
    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.MAIL_UNAVAILABLE);
    }
}
