package com.xuan.service;

import com.xuan.entity.BlogRssSubscription;

/** 发送验证码、订阅确认和站点更新通知。 */
public interface EmailService {

    /** 发送纯文本和 HTML 两种正文。 */
    void send(String to, String subject, String text, String html);

    /** 订阅申请提交后发送确认链接。 */
    void confirmAfterCommit(BlogRssSubscription row);

    /** 发布事务完成后复核文章可见性并通知订阅者。 */
    void afterArticlePublished(long id);

    /** 审核提交后，仅通知仍可查看回复的用户。 */
    void afterMessageApproved(long id);
}
