package com.xuan.service.impl;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.MessageRow;
import com.xuan.entity.BlogMessage;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.MailProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.EmailService;
import com.xuan.utils.DiscussionUtils;
import com.xuan.utils.EmailTemplateUtils;
import com.xuan.utils.TokenUtils;
import jakarta.mail.MessagingException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/**
 * 邮件通知服务实现类
 * 事务提交后发送订阅确认、文章发布和留言回复通知，投递前复核内容可见性。
 */
@Service
@Slf4j
public class EmailServiceImpl implements EmailService {

    /**
     * 邮件订阅数据访问接口
     */
    private final SubscriptionMapper subscriptionMapper;

    /**
     * 文章数据访问接口，用于投递前复核文章公开状态
     */
    private final ArticleMapper articleMapper;

    /**
     * 留言数据访问接口，用于核对回复与祖先链可见性
     */
    private final MessageMapper messageMapper;

    /**
     * Redis 字符串模板，用于保存订阅确认与退订一次性票据
     */
    private final StringRedisTemplate redis;

    /**
     * 认证配置属性，提供票据键的统一 Redis 前缀
     */
    private final AuthProperties auth;

    /**
     * 邮件发送器按需提供者，支持在未配置 SMTP 时延迟获取
     */
    private final ObjectProvider<JavaMailSender> senders;

    /**
     * Spring Mail 默认发件人账号，未显式配置发件地址时作为回退值
     */
    private final String username;

    /**
     * 邮件业务配置属性，控制发送开关、发件人名称及确认/退订页面地址
     */
    private final MailProperties mailProperties;

    /**
     * 公开站点配置属性，用于拼接文章和订阅操作链接
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * JSON 序列化器，用于序列化票据载荷
     */
    private final JsonMapper jsonMapper;

    /**
     * 系统时钟，用于生成判断文章公开状态的 UTC 时间
     */
    private final Clock clock;

    /**
     * 虚拟线程任务执行器，用于事务提交后异步投递订阅通知
     */
    private final ExecutorService virtualTaskExecutor;

    /**
     * 构造邮件通知服务实现类
     *
     * @param subscriptionMapper   邮件订阅数据访问接口
     * @param articleMapper        文章数据访问接口
     * @param messageMapper        留言数据访问接口
     * @param redis                Redis 字符串模板
     * @param auth                 认证配置属性
     * @param senders              JavaMailSender 按需提供者
     * @param username             默认 SMTP 发件人账号
     * @param mailProperties       邮件业务配置属性
     * @param publicSiteProperties 公开站点配置属性
     * @param jsonMapper           JSON 序列化器
     * @param clock                系统时钟
     * @param virtualTaskExecutor  虚拟线程任务执行器
     */
    public EmailServiceImpl(
            SubscriptionMapper subscriptionMapper,
            ArticleMapper articleMapper,
            MessageMapper messageMapper,
            StringRedisTemplate redis,
            AuthProperties auth,
            ObjectProvider<JavaMailSender> senders,
            @Value("${spring.mail.username:}") String username,
            MailProperties mailProperties,
            PublicSiteProperties publicSiteProperties,
            JsonMapper jsonMapper,
            Clock clock,
            @Qualifier("virtualTaskExecutor") ExecutorService virtualTaskExecutor) {
        this.subscriptionMapper = subscriptionMapper;
        this.articleMapper = articleMapper;
        this.messageMapper = messageMapper;
        this.redis = redis;
        this.auth = auth;
        this.senders = senders;
        this.username = username;
        this.mailProperties = mailProperties;
        this.publicSiteProperties = publicSiteProperties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.virtualTaskExecutor = virtualTaskExecutor;
    }

    /**
     * 在订阅申请事务提交后同步发送订阅确认邮件
     * 签发 24 小时有效的一次性确认票据；发送失败时向调用方抛出异常，允许用户重新申请发信
     *
     * @param row 已保存的订阅申请记录
     */
    @Override
    public void confirmAfterCommit(BlogRssSubscription row) {
        afterCommit(() -> {
            // 1. 构造确认载荷并在 Redis 中签发 24 小时有效的一次性确认票据
            var value = new SubscriptionServiceImpl.Confirmation(row.getUserId(), row.getSubscriptionId(),
                    row.getEmail(), row.getUpdateTime());
            String ticket = issue("confirm", jsonMapper.writeValueAsString(value), Duration.ofDays(1));

            // 2. 组装确认链接并同步发送文本与 HTML 邮件
            String url = link(mailProperties.getConfirmUrl(), "confirm", ticket);
            send(row.getEmail(), "确认邮件订阅", "点击下方链接即可直接确认订阅，无需登录。\n"
                    + url + "\n链接 24 小时内有效。若未申请订阅，请忽略此邮件。", EmailTemplateUtils.subscriptionConfirmation(url));
        });
    }

    /**
     * 构造订阅确认或退订跳转链接
     * 未自定义目标页面时默认使用博客基址拼接路径，并保留自定义页面原有查询参数
     *
     * @param page   自定义目标页面地址，可为空
     * @param action 操作路径段（如 confirm、unsubscribe）
     * @param ticket 一次性操作票据
     * @return 附带 ticket 查询参数的完整链接
     */
    String link(String page, String action, String ticket) {
        if (page == null || page.isBlank()) {
            page = publicSiteProperties.base("blog") + "/subscription/" + action;
        }
        return UriComponentsBuilder.fromUriString(page).replaceQueryParam("ticket", ticket).build(true).toUriString();
    }

    /**
     * 在文章首次公开发布事务提交后异步通知已确认订阅者
     *
     * @param id 新发布文章 ID
     */
    @Override
    public void afterArticlePublished(long id) {
        asyncAfterCommit(() -> article(id));
    }

    /**
     * 在留言回复审核通过事务提交后异步通知原留言作者
     *
     * @param id 审核通过的回复留言 ID
     */
    @Override
    public void afterMessageApproved(long id) {
        asyncAfterCommit(() -> reply(id));
    }

    /**
     * 注册事务提交后的回调任务
     *
     * @param task 事务提交后执行的任务
     */
    private void afterCommit(Runnable task) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                task.run();
            }
        });
    }

    /**
     * 注册事务提交后在虚拟线程池中异步执行的任务，提交被拒绝时记录错误日志
     *
     * @param task 待异步执行的通知任务
     */
    private void asyncAfterCommit(Runnable task) {
        afterCommit(() -> {
            try {
                virtualTaskExecutor.execute(() -> attempt(task));
            } catch (RejectedExecutionException error) {
                log.error("订阅通知任务提交失败");
            }
        });
    }

    /**
     * 安全执行单次通知任务，捕获运行时异常仅记录异常类型而不泄露敏感内容
     *
     * @param task 通知投递逻辑
     */
    private void attempt(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException error) {
            log.error("订阅通知发送失败，异常类型为 {}", error.getClass().getSimpleName());
        }
    }

    /**
     * 按游标分批向已确认订阅者投递新文章发布通知
     * 每次投递前复核文章是否仍处于公开状态，若文章中途下架则立即终止本轮群发
     *
     * @param id 文章 ID
     */
    private void article(long id) {
        long after = 0;
        while (true) {
            // 1. 按订阅 ID 游标拉取下一批有效订阅者，空批次则结束投递
            List<BlogRssSubscription> batch = subscriptionMapper.recipients(after);
            if (batch.isEmpty()) {
                return;
            }

            // 2. 逐位投递前复核文章当前公开状态，单人失败互不影响
            for (BlogRssSubscription candidate : batch) {
                ArticleRow row = articleMapper.publicById(id, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
                if (row == null) {
                    return;
                }
                after = candidate.getSubscriptionId();
                attempt(() -> send(candidate.getUserId(), "新文章发布", "您订阅的博客有新文章发布了：",
                        row.getTitle(), "阅读全文 →", publicSiteProperties.articleUrl(row.getSlug())));
            }
        }
    }

    /**
     * 向被回复的留言作者投递新回复通知
     * 复核回复审核状态、父留言提醒开关及整条祖先链可见性，邮件中不携带私密留言正文
     *
     * @param id 回复留言 ID
     */
    private void reply(long id) {
        // 1. 校验回复本身已审核通过且确实属于子回复
        MessageRow reply = messageMapper.scoped(id, null);
        if (reply == null || reply.getStatus() != StatusConstant.REVIEW_APPROVED || reply.getParentId() == null) {
            return;
        }

        // 2. 校验父留言存在、开启了回复提醒，且排除用户自己回复自己
        MessageRow parent = messageMapper.scoped(reply.getParentId(), null);
        if (parent == null || parent.getNotifyReply() != 1 || parent.getUserId()
                .equals(reply.getUserId())) {
            return;
        }

        // 3. 沿回复祖先链逐级加载节点校验可见性，避免全表扫描留言表
        Map<Long, BlogMessage> ancestors = loadAncestorChain(reply, parent);
        if (!DiscussionUtils.visible(id, ancestors, parent.getUserId())) {
            return;
        }

        // 4. 向仍保持有效邮件订阅的父留言作者发送提醒，不附带留言原文
        send(parent.getUserId(), "留言收到新回复", "你的留言收到新回复，请登录查看：",
                "登录后查看留言回复", "查看回复 →", publicSiteProperties.base("blog") + "/messages");
    }

    /**
     * 沿回复及其父留言向上加载完整祖先节点链
     * 遇到缺失节点或环状引用时自动停止，供可见性策略校验使用
     *
     * @param reply  当前回复留言
     * @param parent 直接父留言
     * @return 祖先链节点映射（键为留言 ID）
     */
    private Map<Long, BlogMessage> loadAncestorChain(MessageRow reply, MessageRow parent) {
        // 1. 以当前回复和直接父留言作为起点建立节点映射
        Map<Long, BlogMessage> chain = new HashMap<>();
        chain.put(reply.getMessageId(), toNode(reply));
        chain.put(parent.getMessageId(), toNode(parent));

        // 2. 沿 parentId 逐级向上回溯补齐祖先节点，借助已访问集合防止死循环
        Long nextId = parent.getParentId();
        while (nextId != null && !chain.containsKey(nextId)) {
            MessageRow ancestor = messageMapper.scoped(nextId, null);
            if (ancestor == null) {
                break;
            }
            chain.put(ancestor.getMessageId(), toNode(ancestor));
            nextId = ancestor.getParentId();
        }
        return chain;
    }

    /**
     * 将留言行数据转换为可见性校验所需的精简节点实体
     *
     * @param row 留言查询行
     * @return 精简后的留言实体节点
     */
    private static BlogMessage toNode(MessageRow row) {
        return BlogMessage.builder()
                .messageId(row.getMessageId())
                .userId(row.getUserId())
                .parentId(row.getParentId())
                .status(row.getStatus())
                .isSecret(row.getIsSecret())
                .createTime(row.getCreateTime())
                .build();
    }

    /**
     * 向指定用户投递带退订链接的订阅通知邮件
     * 投递前实时复核用户账号、邮箱及已确认的订阅状态，并签发 30 天有效的退订票据
     *
     * @param userId      接收通知的用户 ID
     * @param subject     邮件主题
     * @param description 通知引导文案
     * @param detail      通知核心摘要或标题
     * @param buttonText  操作按钮文案
     * @param url         点击跳转链接
     */
    private void send(long userId, String subject, String description, String detail, String buttonText, String url) {
        // 1. 投递前复核该用户仍持有有效且已确认的邮件订阅
        BlogRssSubscription row = subscriptionMapper.confirmed(userId);
        if (row == null) {
            return;
        }

        // 2. 签发 30 天有效的一次性退订票据并拼装退订链接
        var value = new SubscriptionServiceImpl.Unsubscribe(row.getSubscriptionId(), row.getEmail(),
                row.getVerifiedAt(), row.getSubscribeTime());
        String ticket = issue("unsubscribe", jsonMapper.writeValueAsString(value), Duration.ofDays(30));
        String unsubscribeUrl = link(mailProperties.getUnsubscribeUrl(), "unsubscribe", ticket);

        // 3. 组装纯文本与 HTML 模板内容执行发信
        send(row.getEmail(), subject, description + "\n" + detail + "\n" + url + "\n退订：" + unsubscribeUrl,
                EmailTemplateUtils.notification(subject + "通知", description, detail, buttonText, url, unsubscribeUrl));
    }

    /**
     * 签发订阅操作一次性随机票据并存入 Redis
     *
     * @param kind  票据类型（如 confirm、unsubscribe）
     * @param value 序列化后的票据载荷
     * @param ttl   票据有效期
     * @return 生成的随机票据字符串
     */
    String issue(String kind, String value, Duration ttl) {
        String ticket = TokenUtils.random();
        redis.opsForValue().set(SubscriptionServiceImpl.ticketKey(auth, kind, ticket), value, ttl);
        return ticket;
    }

    /**
     * 发送同时包含纯文本与 HTML 内容的 MIME 邮件
     * 邮件功能关闭、缺少发件配置或 SMTP 发送异常时统一抛出 503 服务不可用错误
     *
     * @param to      收件人邮箱地址
     * @param subject 邮件主题
     * @param text    纯文本正文
     * @param html    HTML 富文本正文
     */
    @Override
    public void send(String to, String subject, String text, String html) {
        // 1. 校验邮件开关、JavaMailSender 实例及发件人地址是否就绪
        JavaMailSender sender = mailProperties.isEnabled() ? senders.getIfAvailable() : null;
        String from = mailProperties.getFrom();
        if (from == null || from.isBlank()) {
            from = username;
        }
        if (sender == null || from == null || from.isBlank()) {
            throw unavailable();
        }

        // 2. 构造 UTF-8 多部分 MIME 邮件并投递，隐藏底层传输异常细节
        try {
            MimeMessageHelper message = new MimeMessageHelper(
                    sender.createMimeMessage(), true, StandardCharsets.UTF_8.name());
            message.setFrom(from, mailProperties.getFromName());
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text, html);
            sender.send(message.getMimeMessage());
        } catch (MailException | MessagingException | UnsupportedEncodingException error) {
            throw unavailable();
        }
    }

    /**
     * 构造统一的邮件服务不可用异常，避免暴露底层发信配置或异常详情
     *
     * @return 503 服务不可用业务异常
     */
    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.MAIL_UNAVAILABLE);
    }
}
