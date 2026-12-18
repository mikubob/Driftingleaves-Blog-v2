package com.xuan.client;

/**
 * 邮件发送接口，SMTP 接受邮件后才返回成功。
 */
public interface MailClient {

    /**
     * 发送服务端生成的邮件，同时提供纯文本和 HTML 正文。
     *
     * @param to 已校验的收件人邮箱
     * @param subject 邮件主题
     * @param text 纯文本正文
     * @param html HTML 正文
     */
    void send(String to, String subject, String text, String html);
}
