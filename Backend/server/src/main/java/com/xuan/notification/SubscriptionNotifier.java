package com.xuan.notification;

import com.xuan.client.MailClient;
import com.xuan.constant.StatusConstant;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ArticleRow;
import com.xuan.model.MessageNode;
import com.xuan.model.MessageRow;
import com.xuan.model.SubscriptionUnsubscribe;
import com.xuan.policy.MessageVisibilityPolicy;
import com.xuan.properties.MailProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.store.SubscriptionTicketStore;
import com.xuan.utils.EmailTemplateUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * 发送文章发布和留言回复通知，事务提交后才发给已确认的订阅，不发送私密原文。
 */
@Component
public class SubscriptionNotifier {

    private final SubscriptionMapper subscriptionMapper;
    private final UserMapper userMapper;
    private final ArticleMapper articleMapper;
    private final MessageMapper messageMapper;
    private final SubscriptionTicketStore subscriptionTicketStore;
    private final MailClient mailClient;
    private final MailProperties mailProperties;
    private final PublicSiteProperties publicSiteProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final ExecutorService executor;
    private final Semaphore deliveries;
    private final TransactionTemplate deliveryTransaction;

    /**
     * 初始化邮件通知，使用专用线程池，不传递请求线程、Token 或会话信息。
     *
     * @param subscriptionMapper 订阅数据访问接口
     * @param userMapper 用户数据访问接口
     * @param articleMapper 文章数据访问接口
     * @param messageMapper 留言数据访问接口
     * @param subscriptionTicketStore 订阅票据存储
     * @param mailClient 邮件发送客户端
     * @param mailProperties 邮件配置
     * @param publicSiteProperties 公开站点配置
     * @param jsonMapper JSON 编解码器
     * @param clock 业务时钟
     * @param transactions 通知查询事务管理器
     * @param executor 专用任务执行器
     */
    public SubscriptionNotifier(SubscriptionMapper subscriptionMapper, UserMapper userMapper, ArticleMapper articleMapper,
            MessageMapper messageMapper, SubscriptionTicketStore subscriptionTicketStore, MailClient mailClient, MailProperties mailProperties,
            PublicSiteProperties publicSiteProperties, JsonMapper jsonMapper, Clock clock, PlatformTransactionManager transactions,
            @Qualifier("mailExecutor") ExecutorService executor) {
        this.subscriptionMapper = subscriptionMapper;
        this.userMapper = userMapper;
        this.articleMapper = articleMapper;
        this.messageMapper = messageMapper;
        this.subscriptionTicketStore = subscriptionTicketStore;
        this.mailClient = mailClient;
        this.mailProperties = mailProperties;
        this.publicSiteProperties = publicSiteProperties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.executor = executor;
        this.deliveries = new Semaphore(mailProperties.getNotificationConcurrency());
        this.deliveryTransaction = new TransactionTemplate(transactions);
        this.deliveryTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * 登记新文章通知，仅首次发布时调用，回滚、重新上架和普通编辑不触发。
     *
     * @param id 首次发布的文章 ID
     */
    public void afterArticlePublished(long id) {
        afterCommit(() -> article(id));
    }

    /**
     * 登记留言回复通知，仅审核实际通过或免审创建时调用，不重复通知相同审核结果。
     *
     * @param id 已通过的留言 ID
     */
    public void afterMessageApproved(long id) {
        afterCommit(() -> deliver(() -> reply(id)));
    }

    /**
     * 事务提交后发送邮件，发送失败只记录固定错误，不回滚已保存的内容。
     */
    private void afterCommit(Runnable task) {
        // 通知在提交后进入内存队列，进程退出可能丢失。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 事务提交后，将邮件任务交给线程池。
             */
            @Override
            public void afterCommit() {
                // 1. 提交异步任务并处理入队失败
                try {
                    executor.submit(() -> {
                        // 2. 在工作线程内单独处理投递失败
                        try {
                            task.run();
                        } catch (RuntimeException error) {
                            failed();
                        }
                    });
                } catch (RuntimeException error) {
                    failed();
                }
            }
        });
    }

    /**
     * 每批读取 100 个订阅并等待本批投递结束，避免一次加载全部收件人。
     */
    private void article(long id) {
        long after = 0;
        while (true) {
            // 1. 每批发送前确认文章仍公开
            if (articleMapper.publicById(id, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)) == null) {
                return;
            }
            // 2. 按订阅编号继续读取下一批
            List<BlogRssSubscription> batch = subscriptionMapper.recipients(after);
            if (batch.isEmpty()) {
                return;
            }
            // 本批任务随父任务结束，容器关闭邮件执行器时仍能完成已接收的群发。
            try (ExecutorService recipients = Executors.newThreadPerTaskExecutor(Thread.ofVirtual()
                    .name("mail-recipient-", 0).inheritInheritableThreadLocals(false).factory())) {
                for (BlogRssSubscription candidate : batch) {
                    after = candidate.getSubscriptionId();
                    recipients.submit(() -> deliver(() -> articleRecipient(id, candidate)));
                }
            }
        }
    }

    /**
     * 获得发送名额后重新查询文章和订阅，等待期间下架、退订或换邮箱的收件人不发送。
     */
    private void articleRecipient(long id, BlogRssSubscription candidate) {
        ArticleRow row = articleMapper.publicById(id, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        if (row == null) {
            return;
        }
        deliverToCurrentSubscription(candidate.getUserId(), candidate, "新文章发布", "您订阅的博客有新文章发布了：",
                row.getTitle(), "阅读全文 →",
                publicSiteProperties.articleUrl(row.getSlug()));
    }

    /**
     * 限制文章和留言通知的总并发，单封失败不影响其他收件人，中断时恢复标记。
     */
    private void deliver(Runnable task) {
        // 1. 等待可用的发送名额
        try {
            deliveries.acquire();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            failed();
            return;
        }
        // 2. 无论投递是否成功都归还名额
        try {
            task.run();
        } catch (RuntimeException error) {
            failed();
        } finally {
            deliveries.release();
        }
    }

    /**
     * 发送留言回复通知，只提醒直接被回复的人，使用已确认的订阅邮箱，不包含留言原文。
     */
    private void reply(long id) {
        // 1. 核对回复和被回复的留言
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
        Map<Long, MessageNode> ancestors = loadAncestorChain(reply, parent);
        if (!MessageVisibilityPolicy.visible(id, ancestors, parent.getUserId())) {
            return;
        }
        // 2. 仅向当前仍订阅的用户投递
        deliverToCurrentSubscription(parent.getUserId(), null, "留言收到新回复", "你的留言收到新回复，请登录查看：",
                "登录后查看留言回复", "查看回复 →", publicSiteProperties.base("blog") + "/messages");
    }

    /**
     * 沿回复及其父留言向上加载祖先节点，遇到缺失或循环时停止，供可见性策略校验。
     */
    private Map<Long, MessageNode> loadAncestorChain(MessageRow reply, MessageRow parent) {
        // 1. 从回复和父留言开始建立索引
        Map<Long, MessageNode> chain = new HashMap<>();
        chain.put(reply.getMessageId(), toNode(reply));
        chain.put(parent.getMessageId(), toNode(parent));
        // 2. 沿父链补齐节点并防止循环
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
     * 从留言记录中提取检查可见性所需的节点信息。
     */
    private static MessageNode toNode(MessageRow row) {
        return MessageNode.builder()
                .messageId(row.getMessageId())
                .userId(row.getUserId())
                .parentId(row.getParentId())
                .status(row.getStatus())
                .isSecret(row.getIsSecret())
                .createTime(row.getCreateTime())
                .build();
    }

    /**
     * 短事务内锁住收件用户并复查最新已确认订阅，释放锁和数据库连接后再在事务外执行 SMTP 发送。
     */
    private void deliverToCurrentSubscription(long userId, BlogRssSubscription candidate, String subject,
            String description, String detail, String buttonText, String url) {
        // 1. 锁定用户并查询当前有效订阅
        BlogRssSubscription current = deliveryTransaction.execute(status -> {
            userMapper.lockById(userId);
            BlogRssSubscription row = subscriptionMapper.confirmed(userId);
            if (row == null) {
                return null;
            }
            // 2. 排除排队期间变更的订阅
            if (candidate != null && (!row.getSubscriptionId().equals(candidate.getSubscriptionId())
                    || !Objects.equals(row.getEmail(), candidate.getEmail())
                    || !Objects.equals(row.getSubscribeTime(), candidate.getSubscribeTime()))) {
                return null;
            }
            return row;
        });
        if (current == null) {
            return;
        }
        send(current, subject, description, detail, buttonText, url);
    }

    /**
     * 发送订阅邮件，并生成本轮退订票据，重复退订也返回成功。
     */
    private void send(BlogRssSubscription row, String subject, String description, String detail, String buttonText,
            String url) {
        // 1. 获取当前订阅轮次
        String round = subscriptionTicketStore.deliveryRound(row.getSubscriptionId());
        if (round == null) {
            throw new IllegalStateException("订阅邮件轮次缺失");
        }
        // 2. 生成本轮订阅专用的退订票据
        String ticket = subscriptionTicketStore.unsubscribeTicket(jsonMapper.writeValueAsString(
                SubscriptionUnsubscribe.builder()
                        .subscriptionId(row.getSubscriptionId())
                        .email(row.getEmail())
                        .verifiedAt(row.getVerifiedAt())
                        .subscribeTime(row.getSubscribeTime())
                        .round(round)
                        .build()));
        // 3. 将退订链接随通知一起发送
        String unsubscribeUrl = mailProperties.getUnsubscribeUrl() + "#unsubscribeTicket=" + ticket;
        mailClient.send(row.getEmail(), subject, description + "\n" + detail + "\n" + url + "\n退订：" + unsubscribeUrl,
                EmailTemplateUtils.notification(subject + "通知", description, detail, buttonText, url, unsubscribeUrl));
    }

    /**
     * 记录发信失败，不保存邮箱、原文、票据或 SMTP 异常详情。
     */
    private static void failed() {
        System.getLogger(SubscriptionNotifier.class.getName())
                .log(System.Logger.Level.ERROR, "订阅通知发送失败，请检查邮件服务");
    }
}
