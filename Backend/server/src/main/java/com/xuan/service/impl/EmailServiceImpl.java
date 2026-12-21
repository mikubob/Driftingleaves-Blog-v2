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

/** 发送文章发布和留言回复通知，事务提交后才发给已确认的订阅，不发送私密原文。 */
@Service
@Slf4j
public class EmailServiceImpl implements EmailService {

    private final SubscriptionMapper subscriptionMapper;
    private final ArticleMapper articleMapper;
    private final MessageMapper messageMapper;
    private final StringRedisTemplate redis;
    private final AuthProperties auth;
    private final ObjectProvider<JavaMailSender> senders;
    private final String username;
    private final MailProperties mailProperties;
    private final PublicSiteProperties publicSiteProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final ExecutorService virtualTaskExecutor;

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

    /** 申请提交后同步发信，失败时向申请人返回错误，允许重发。 */
    @Override
    public void confirmAfterCommit(BlogRssSubscription row) {
        afterCommit(() -> {
            var value = new SubscriptionServiceImpl.Confirmation(row.getUserId(), row.getSubscriptionId(),
                    row.getEmail(), row.getUpdateTime());
            String ticket = issue("confirm", jsonMapper.writeValueAsString(value), Duration.ofDays(1));
            String url = link(mailProperties.getConfirmUrl(), "confirm", ticket);
            send(row.getEmail(), "确认邮件订阅", "点击下方链接即可直接确认订阅，无需登录。\n"
                    + url + "\n链接 24 小时内有效。若未申请订阅，请忽略此邮件。", EmailTemplateUtils.subscriptionConfirmation(url));
        });
    }

    /** 未覆盖页面时从博客基址构造链接，保留自定义页面原有参数。 */
    String link(String page, String action, String ticket) {
        if (page == null || page.isBlank()) {
            page = publicSiteProperties.base("blog") + "/subscription/" + action;
        }
        return UriComponentsBuilder.fromUriString(page).replaceQueryParam("ticket", ticket).build(true).toUriString();
    }

    /** 发布事务提交后异步通知。 */
    @Override
    public void afterArticlePublished(long id) {
        asyncAfterCommit(() -> article(id));
    }

    /** 审核事务提交后异步通知。 */
    @Override
    public void afterMessageApproved(long id) {
        asyncAfterCommit(() -> reply(id));
    }

    private void afterCommit(Runnable task) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                task.run();
            }
        });
    }

    private void asyncAfterCommit(Runnable task) {
        afterCommit(() -> {
            try {
                virtualTaskExecutor.execute(() -> attempt(task));
            } catch (RejectedExecutionException error) {
                log.error("订阅通知任务提交失败");
            }
        });
    }

    private void attempt(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException error) {
            log.error("订阅通知发送失败，异常类型为 {}", error.getClass().getSimpleName());
        }
    }

    private void article(long id) {
        long after = 0;
        while (true) {
            List<BlogRssSubscription> batch = subscriptionMapper.recipients(after);
            if (batch.isEmpty()) {
                return;
            }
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

    private void reply(long id) {
        // 核对回复和被回复的留言
        MessageRow reply = messageMapper.scoped(id, null);
        if (reply == null || reply.getStatus() != StatusConstant.REVIEW_APPROVED || reply.getParentId() == null) {
            return;
        }
        MessageRow parent = messageMapper.scoped(reply.getParentId(), null);
        if (parent == null || parent.getNotifyReply() != 1 || parent.getUserId()
                .equals(reply.getUserId())) {
            return;
        }
        // 只沿回复的祖先链逐级查询节点做可见性校验，不再全表加载 blog_message。
        Map<Long, BlogMessage> ancestors = loadAncestorChain(reply, parent);
        if (!DiscussionUtils.visible(id, ancestors, parent.getUserId())) {
            return;
        }
        // 仅向当前仍订阅的用户投递
        send(parent.getUserId(), "留言收到新回复", "你的留言收到新回复，请登录查看：",
                "登录后查看留言回复", "查看回复 →", publicSiteProperties.base("blog") + "/messages");
    }

    /** 沿回复及其父留言向上加载祖先节点，遇到缺失或循环时停止，供可见性策略校验。 */
    private Map<Long, BlogMessage> loadAncestorChain(MessageRow reply, MessageRow parent) {
        // 从回复和父留言开始建立索引
        Map<Long, BlogMessage> chain = new HashMap<>();
        chain.put(reply.getMessageId(), toNode(reply));
        chain.put(parent.getMessageId(), toNode(parent));
        // 沿父链补齐节点并防止循环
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

    /** 从留言记录中提取检查可见性所需的节点信息。 */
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

    /** 投递前复核账号、邮箱和订阅状态。 */
    private void send(long userId, String subject, String description, String detail, String buttonText, String url) {
        BlogRssSubscription row = subscriptionMapper.confirmed(userId);
        if (row == null) {
            return;
        }
        var value = new SubscriptionServiceImpl.Unsubscribe(row.getSubscriptionId(), row.getEmail(),
                row.getVerifiedAt(), row.getSubscribeTime());
        String ticket = issue("unsubscribe", jsonMapper.writeValueAsString(value), Duration.ofDays(30));
        String unsubscribeUrl = link(mailProperties.getUnsubscribeUrl(), "unsubscribe", ticket);
        send(row.getEmail(), subject, description + "\n" + detail + "\n" + url + "\n退订：" + unsubscribeUrl,
                EmailTemplateUtils.notification(subject + "通知", description, detail, buttonText, url, unsubscribeUrl));
    }

    String issue(String kind, String value, Duration ttl) {
        String ticket = TokenUtils.random();
        redis.opsForValue().set(SubscriptionServiceImpl.ticketKey(auth, kind, ticket), value, ttl);
        return ticket;
    }

    @Override
    public void send(String to, String subject, String text, String html) {
        JavaMailSender sender = mailProperties.isEnabled() ? senders.getIfAvailable() : null;
        String from = mailProperties.getFrom();
        if (from == null || from.isBlank()) {
            from = username;
        }
        if (sender == null || from == null || from.isBlank()) {
            throw unavailable();
        }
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

    /** 返回邮件服务不可用错误，不带发送异常详情。 */
    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.MAIL_UNAVAILABLE);
    }
}
