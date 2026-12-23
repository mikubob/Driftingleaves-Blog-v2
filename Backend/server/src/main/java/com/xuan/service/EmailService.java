package com.xuan.service;

import com.xuan.entity.BlogRssSubscription;

/**
 * 邮件通知服务接口 - 定义邮件发送及站点通知管理相关的业务操作方法
 * 涵盖多格式邮件投递、订阅确认链接发送以及文章发布和留言审核后的事务提交触发通知
 */
public interface EmailService {

    /**
     * 发送同时包含纯文本与 HTML 正文的邮件
     * 通过底层邮件客户端投递多格式内容，供验证码、订阅确认和更新通知复用
     *
     * @param to 收件人邮箱地址
     * @param subject 邮件主题
     * @param text 纯文本正文内容
     * @param html HTML 格式正文内容
     */
    void send(String to, String subject, String text, String html);

    /**
     * 在订阅申请事务提交后发送确认邮件
     * 生成带一次性确认票据的验证链接并同步投递，投递失败时允许申请人重新发起
     *
     * @param row 已落库的待确认订阅记录
     */
    void confirmAfterCommit(BlogRssSubscription row);

    /**
     * 在文章发布事务提交后异步通知订阅者
     * 事务完成后重新复核文章公开可见性，仅向已确认的有效订阅者发送更新通知
     *
     * @param id 已发布的文章 ID
     */
    void afterArticlePublished(long id);

    /**
     * 在留言审核事务提交后异步通知相关用户
     * 事务完成后复核留言及回复可见范围，仅通知当前仍具备查看权限的目标用户
     *
     * @param id 已审核通过的留言 ID
     */
    void afterMessageApproved(long id);
}
