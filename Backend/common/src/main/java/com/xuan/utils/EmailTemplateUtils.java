package com.xuan.utils;

import cn.hutool.core.util.EscapeUtil;

import java.time.Year;

/**
 * 邮件模板工具类 - 生成系统验证码、订阅确认与业务通知的 HTML 卡片邮件正文
 * 所有动态文本与链接在拼接前均执行 HTML4 转义并使用内联样式，兼容主流邮箱客户端且防 XSS 注入。
 */
public final class EmailTemplateUtils {

    private EmailTemplateUtils() {
    }

    /**
     * 生成邮箱验证码 HTML 邮件正文
     * 展示本次验证的操作用途、6 位验证码卡片及 5 分钟有效期安全提示。
     *
     * @param action 验证码对应的业务操作描述（如注册账号、重置密码）
     * @param code   待发送的一次性邮箱验证码
     * @return 完整的 HTML 邮件正文
     */
    public static String verificationCode(String action, String code) {
        String content = """
                <h2 style="margin:0 0 24px;color:#333;font-size:20px;font-weight:500;">您好！</h2>
                <p style="margin:0 0 26px;">请使用以下验证码完成%s：</p>
                <div style="padding:24px 16px;background:#f9f9f9;border:1px solid #ddd;border-radius:8px;text-align:center;">
                    <p style="margin:0 0 16px;color:#666;font-size:14px;">验证码</p>
                    <div style="display:inline-block;padding:12px 24px;border:1px solid #333;border-radius:6px;background:#fff;">
                        <strong style="color:#333;font-size:28px;letter-spacing:6px;font-family:'Courier New',monospace;">%s</strong>
                    </div>
                    <p style="margin:16px 0 0;color:#888;font-size:13px;">有效期 5 分钟，请及时使用</p>
                </div>
                <p style="margin:24px 0 0;color:#888;font-size:13px;">验证码仅用于本次操作，请勿向他人透露。若非本人操作，请忽略。</p>
                """.formatted(EscapeUtil.escapeHtml4(action), EscapeUtil.escapeHtml4(code));
        return layout("邮箱验证 · " + action, content);
    }

    /**
     * 生成邮件订阅确认 HTML 正文
     * 提供 24 小时有效的免登录一键确认按钮。
     *
     * @param url 包含订阅确认票据的跳转链接
     * @return 完整的订阅确认 HTML 邮件正文
     */
    public static String subscriptionConfirmation(String url) {
        String content = """
                <h2 style="margin:0 0 24px;color:#333;font-size:20px;font-weight:500;">您好！</h2>
                <p style="margin:0 0 26px;">点击下方链接即可直接确认订阅，无需登录。</p>
                <div style="padding:24px;background:#f9f9f9;border:1px solid #eee;border-radius:8px;">
                    %s
                    <p style="margin:20px 0 0;color:#888;font-size:13px;">链接 24 小时内有效。若未申请订阅，请忽略此邮件。</p>
                </div>
                """.formatted(button("确认订阅 →", url));
        return layout("确认邮件订阅", content);
    }

    /**
     * 生成新文章发布、评论回复或留言回复通知的 HTML 邮件正文
     * 正文摘要由调用方控制，不直接拼接私密原文，并在页底提供独立退订入口。
     *
     * @param title          邮件卡片主标题
     * @param description    通知场景引导说明
     * @param detail         通知核心内容标题或摘要
     * @param buttonText     主操作按钮文案
     * @param url            点击按钮后的目标跳转链接
     * @param unsubscribeUrl 退订通知的专属链接
     * @return 完整的通知 HTML 邮件正文
     */
    public static String notification(String title, String description, String detail, String buttonText,
            String url, String unsubscribeUrl) {
        String content = """
                <h2 style="margin:0 0 24px;color:#333;font-size:20px;font-weight:500;">您好！</h2>
                <p style="margin:0 0 26px;">%s</p>
                <div style="padding:24px;background:#f9f9f9;border:1px solid #eee;border-radius:8px;">
                    <h3 style="margin:0 0 24px;color:#333;font-size:20px;font-weight:500;overflow-wrap:anywhere;">%s</h3>
                    %s
                </div>
                <p style="margin:24px 0 0;color:#888;font-size:13px;">如不再接收通知，可
                    <a href="%s" style="color:#666;text-decoration:underline;">退订邮件</a>。
                </p>
                """.formatted(EscapeUtil.escapeHtml4(description), EscapeUtil.escapeHtml4(detail),
                button(buttonText, url), EscapeUtil.escapeHtml4(unsubscribeUrl));
        return layout(title, content);
    }

    /**
     * 生成邮件内联样式操作按钮 HTML 片段
     * 对链接地址与按钮文案均做 HTML4 转义并置于双引号属性内。
     *
     * @param text 按钮显示文案
     * @param url  按钮跳转地址
     * @return 转义后的按钮 HTML 片段
     */
    private static String button(String text, String url) {
        return """
                <a href="%s" style="display:inline-block;padding:12px 28px;background:#333;\
                border-radius:6px;color:#fff;font-size:16px;text-decoration:none;">%s</a>
                """.formatted(EscapeUtil.escapeHtml4(url), EscapeUtil.escapeHtml4(text));
    }

    /**
     * 组装统一品牌页眉、主体卡片与版权页脚的完整 HTML 文档
     * 全程使用 table 布局与内联样式，避免部分邮箱客户端剔除 style 标签后破坏排版。
     *
     * @param title   文档标题与页眉副标题
     * @param content 已完成动态字段转义的主体 HTML 片段
     * @return 完整的 HTML 邮件文档字符串
     */
    private static String layout(String title, String content) {
        return """
                <!DOCTYPE html>
                <html lang="zh-CN">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <title>%s</title>
                </head>
                <body style="margin:0;padding:0;background:#f5f5f5;font-family:'PingFang SC','Microsoft YaHei',Arial,sans-serif;">
                    <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#f5f5f5;">
                        <tr><td align="center" style="padding:40px 16px;">
                            <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="max-width:600px;\
                background:#fff;border-radius:8px;overflow:hidden;box-shadow:0 2px 10px rgba(0,0,0,0.1);">
                                <tr><td align="center" style="padding:28px 20px;background:#333;">
                                    <h1 style="margin:0;color:#fff;font-size:24px;font-weight:500;">DriftingLeaves</h1>
                                    <p style="margin:12px 0 0;color:#bbb;font-size:14px;">—— %s ——</p>
                                </td></tr>
                                <tr><td style="padding:36px 30px;color:#555;font-size:15px;line-height:1.7;overflow-wrap:anywhere;">
                                    %s
                                </td></tr>
                                <tr><td align="center" style="padding:20px 16px;background:#222;color:#aaa;font-size:12px;line-height:1.8;">
                                    此为系统自动发送的邮件，请勿直接回复<br>
                                    &copy; %s DriftingLeaves - 保留所有权利
                                </td></tr>
                            </table>
                        </td></tr>
                    </table>
                </body>
                </html>
                """.formatted(EscapeUtil.escapeHtml4(title), EscapeUtil.escapeHtml4(title), content, Year.now());
    }
}
