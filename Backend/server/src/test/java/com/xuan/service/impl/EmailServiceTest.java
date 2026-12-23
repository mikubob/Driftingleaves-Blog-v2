package com.xuan.service.impl;

import com.xuan.exception.BusinessException;
import com.xuan.properties.MailProperties;
import com.xuan.properties.PublicSiteProperties;
import jakarta.mail.Multipart;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 邮件通知服务测试类 - 验证邮件服务实现类的核心业务逻辑与边界场景
 * 覆盖纯文本与 HTML 双格式 MIME 正文构造、SMTP 发送异常脱敏、发送器缺失或禁用拦截，以及订阅回调链接拼接等场景
 */
class EmailServiceTest {

    /**
     * 验证邮件发送能正确组装发件人及双格式正文，并在底层 SMTP 发送失败时隐藏传输细节返回 503
     */
    @Test
    void sendsBothBodyFormatsAndHidesTransportFailure() throws Exception {
        // 1. 准备真实 MimeMessage 与邮件发送器替身
        MailProperties properties = new MailProperties();
        JavaMailSender sender = mock(JavaMailSender.class);
        MimeMessage message = new JavaMailSenderImpl().createMimeMessage();
        when(sender.createMimeMessage()).thenReturn(message);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("sender", sender);
        var client = new EmailServiceImpl(null, null, null, null, null, beans.getBeanProvider(JavaMailSender.class),
                "sender@example.test", properties, null, null, null, null);

        // 2. 发送正常邮件并校验发件人及纯文本、HTML 两部分正文内容
        client.send("reader@example.test", "通知", "正文", "<p>正文</p>");
        verify(sender).send(message);
        assertEquals("DriftingLeaves <sender@example.test>", message.getFrom()[0].toString());
        Multipart parts = (Multipart) message.getContent();
        while (parts.getCount() == 1) {
            parts = (Multipart) parts.getBodyPart(0).getContent();
        }
        assertEquals("正文", parts.getBodyPart(0).getContent());
        assertEquals("<p>正文</p>", parts.getBodyPart(1).getContent());

        // 3. 模拟底层 SMTP 异常，验证对外抛出 503 且不泄露内部错误信息
        doThrow(new MailSendException("SMTP detail")).when(sender).send(message);
        BusinessException failure = assertThrows(BusinessException.class,
                () -> client.send("reader@example.test", "通知", "正文", "<p>正文</p>"));
        assertEquals(503, failure.getStatus());
        assertFalse(failure.getMessage().contains("SMTP detail"));
    }

    /**
     * 验证邮件发送器未装配或邮件开关关闭时，仅在实际触发发送时返回 503 业务异常
     */
    @Test
    void missingOrDisabledSenderFailsOnlyWhenSending() {
        MailProperties properties = new MailProperties();
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        var client = new EmailServiceImpl(null, null, null, null, null, beans.getBeanProvider(JavaMailSender.class),
                "sender@example.test", properties, null, null, null, null);
        assertEquals(503, assertThrows(BusinessException.class,
                () -> client.send("reader@example.test", "通知", "正文", "<p>正文</p>")).getStatus());
        properties.setEnabled(false);
        beans.addBean("sender", mock(JavaMailSender.class));
        assertEquals(503, assertThrows(BusinessException.class,
                () -> client.send("reader@example.test", "通知", "正文", "<p>正文</p>")).getStatus());
    }

    /**
     * 验证订阅确认与退订链接默认基于博客站点根路径拼接，传入自定义目标页时保留原查询参数与锚点
     */
    @Test
    void mailLinksUseBlogBaseAndAllowPageOverrides() {
        var sites = new PublicSiteProperties();
        sites.setBlogBaseUrl("https://blog.example.test/posts/");
        var notifier = new EmailServiceImpl(null, null, null, null, null, null, null, new MailProperties(),
                sites, null, null, null);
        assertEquals("https://blog.example.test/posts/subscription/confirm?ticket=abc",
                notifier.link("", "confirm", "abc"));
        assertEquals("https://blog.example.test/posts/subscription/unsubscribe?ticket=def",
                notifier.link(null, "unsubscribe", "def"));
        assertEquals("https://other.example.test/finish?lang=zh&ticket=abc#result",
                notifier.link("https://other.example.test/finish?lang=zh#result", "confirm", "abc"));
    }
}
