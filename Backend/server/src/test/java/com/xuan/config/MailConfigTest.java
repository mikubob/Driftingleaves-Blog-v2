package com.xuan.config;

import com.xuan.client.MailClient;
import com.xuan.exception.BusinessException;
import com.xuan.properties.MailProperties;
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

/** 使用真实 MIME 消息验证双格式正文，替换外部 SMTP 发送。 */
class MailConfigTest {

    @Test
    void sendsBothBodyFormatsAndHidesTransportFailure() throws Exception {
        MailProperties properties = new MailProperties();
        properties.setEnabled(true);
        properties.setFrom("sender@example.test");
        properties.setConfirmUrl("https://blog.example.test/confirm");
        properties.setUnsubscribeUrl("https://blog.example.test/unsubscribe");
        JavaMailSender sender = mock(JavaMailSender.class);
        MimeMessage message = new JavaMailSenderImpl().createMimeMessage();
        when(sender.createMimeMessage()).thenReturn(message);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("sender", sender);
        MailClient client = new MailConfig().mailClient(properties, beans.getBeanProvider(JavaMailSender.class));

        client.send("reader@example.test", "通知", "正文", "<p>正文</p>");
        verify(sender).send(message);
        Multipart parts = (Multipart) message.getContent();
        while (parts.getCount() == 1) {
            parts = (Multipart) parts.getBodyPart(0).getContent();
        }
        assertEquals("正文", parts.getBodyPart(0).getContent());
        assertEquals("<p>正文</p>", parts.getBodyPart(1).getContent());

        doThrow(new MailSendException("SMTP detail")).when(sender).send(message);
        BusinessException failure = assertThrows(BusinessException.class,
                () -> client.send("reader@example.test", "通知", "正文", "<p>正文</p>"));
        assertEquals(503, failure.getStatus());
        assertFalse(failure.getMessage().contains("SMTP detail"));
    }
}
