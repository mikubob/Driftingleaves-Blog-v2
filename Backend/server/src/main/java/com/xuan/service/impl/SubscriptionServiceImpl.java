package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.client.MailClient;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.CommunityMessages;
import com.xuan.constant.DataScope;
import com.xuan.constant.EnabledStatus;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
import com.xuan.constant.SubscriptionStatus;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.SubscriptionQueryDTO;
import com.xuan.dto.SubscriptionWriteDTO;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.entity.SysUser;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ResourceVersion;
import com.xuan.model.SubscriptionConfirmation;
import com.xuan.model.SubscriptionUnsubscribe;
import com.xuan.properties.MailProperties;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.ISubscriptionService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.SubscriptionTicketStore;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.EmailTemplateUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.SubscriptionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 邮件订阅服务实现类，处理申请、确认、退订和后台管理。
 * 写入时先锁用户再锁订阅，邮箱唯一性由数据库保证。确认邮件在数据库提交后发送。
 * Redis 票据不随数据库事务回滚，确认和退订时还要核对订阅记录及对应轮次。
 */
@Service
@RequiredArgsConstructor
public class SubscriptionServiceImpl extends ServiceImpl<SubscriptionMapper, BlogRssSubscription> implements ISubscriptionService {

    private final SubscriptionMapper subscriptionMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final SessionManager sessionManager;
    private final SubscriptionTicketStore subscriptionTicketStore;
    private final MailClient mailClient;
    private final MailProperties mailProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final PlatformTransactionManager transactions;

    /**
     * 查询本人订阅。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SubscriptionVO own() {
        long userId = requireMember(null);
        BlogRssSubscription row = subscriptionMapper.byUser(userId);
        return view(row);
    }

    /**
     * 申请订阅并发送确认邮件。
     */
    @Override
    public SubscriptionVO request(SubscriptionWriteDTO request) {
        // 1. 在事务里依次锁住用户与订阅，等待结束后重新检查原会话和订阅权限。
        long actor = requireMember("subscribe");
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        Application application = transaction.execute(status -> {
            SysUser user = userMapper.lockById(actor);
            requireMember("subscribe");
            BlogRssSubscription row = subscriptionMapper.lockByUser(actor);
            requireMember("subscribe");

            // 1.1 申请邮箱必须与账号邮箱一致，已生效的同邮箱订阅无需重发确认信。
            String email = user.getEmail();
            if (email == null || email.isBlank()) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, CommunityMessages.ACCOUNT_EMAIL_REQUIRED);
            }
            email = email.strip().toLowerCase(Locale.ROOT);
            if (!email.equals(request.getEmail())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, CommunityMessages.SUBSCRIPTION_EMAIL_MISMATCH);
            }
            if (row != null && row.getStatus() == SubscriptionStatus.ACTIVE && row.getEmail().equals(email)) {
                return new Application(row, null);
            }

            // 2. 新建或重置待确认订阅，换邮箱后必须重新验证。
            boolean create = row == null;
            if (create) {
                row = new BlogRssSubscription();
                row.setUserId(actor);
            }
            row.setEmail(email);
            row.setStatus(SubscriptionStatus.PENDING);
            row.setVerifiedAt(null);
            row.setSubscribeTime(null);
            row.setUnsubscribeTime(null);
            if (create) {
                subscriptionMapper.insert(row);
            } else {
                subscriptionMapper.replace(row);
            }

            // 2.1 更新投递轮次使旧退订链接失效，再签发本次申请的确认票据。
            String ticket = TokenUtils.random();
            String round = TokenUtils.random();
            subscriptionTicketStore.newDeliveryRound(row.getSubscriptionId());
            SubscriptionConfirmation confirmation = SubscriptionConfirmation.builder()
                    .userId(actor)
                    .subscriptionId(row.getSubscriptionId())
                    .email(row.getEmail())
                    .round(round)
                    .build();
            String payload = jsonMapper.writeValueAsString(confirmation);
            subscriptionTicketStore.issue(ticket, actor, round, payload);
            BlogRssSubscription saved = subscriptionMapper.selectById(row.getSubscriptionId());
            return new Application(saved, ticket);
        });

        // 3. 待确认记录提交后再发邮件，SMTP 失败返回 503，用户可以重新申请确认信。
        if (application.ticket() != null) {
            String url = mailProperties.getConfirmUrl() + "#confirmTicket=" + application.ticket();
            mailClient.send(application.row().getEmail(), "确认邮件订阅", "请登录发起申请的本站账号，并在固定完成页确认：\n"
                    + url + "\n链接24小时内有效。未申请可忽略。", EmailTemplateUtils.subscriptionConfirmation(url));
        }
        return view(application.row());
    }

    /**
     * 确认邮箱并激活订阅。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubscriptionVO confirm(String ticket) {
        // 1. 锁住当前用户及其订阅，锁等待后再次核对原会话。
        long actor = requireMember("subscribe");
        SysUser user = userMapper.lockById(actor);
        requireMember("subscribe");
        BlogRssSubscription row = subscriptionMapper.lockByUser(actor);
        requireMember("subscribe");

        // 2. 票据必须匹配当前用户、账号邮箱和申请轮次，验证后只能消费一次。
        String raw = subscriptionTicketStore.read("confirm", ticket);
        SubscriptionConfirmation value = confirmation(raw);
        if (row == null || row.getStatus() != SubscriptionStatus.PENDING
                || value.getUserId() != actor || value.getSubscriptionId() != row.getSubscriptionId()
                || !value.getEmail().equals(row.getEmail()) || user.getEmail() == null
                || !row.getEmail().equals(user.getEmail().strip().toLowerCase(Locale.ROOT))) {
            throw SubscriptionTicketStore.invalid();
        }
        subscriptionTicketStore.consume(ticket, actor, value.getRound(), raw);

        // 3. 确认后激活订阅并更新投递轮次，旧退订票据不能影响本轮订阅。
        row.setStatus(SubscriptionStatus.ACTIVE);
        row.setVerifiedAt(now());
        row.setSubscribeTime(now());
        row.setUnsubscribeTime(null);
        subscriptionTicketStore.newDeliveryRound(row.getSubscriptionId());
        subscriptionMapper.replace(row);
        BlogRssSubscription saved = subscriptionMapper.selectById(row.getSubscriptionId());
        return view(saved);
    }

    /**
     * 取消本人订阅。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancelOwn() {
        // 1. 先锁本人再锁订阅，每次等锁后重新检查会话和退订权限。
        long actor = requireMember("unsubscribe");
        userMapper.lockById(actor);
        requireMember("unsubscribe");
        BlogRssSubscription row = subscriptionMapper.lockByUser(actor);
        requireMember("unsubscribe");

        // 2. 没有订阅时直接成功，重复退订保留原退订时间。
        if (row != null) {
            cancel(row);
        }
    }

    /**
     * 根据邮件票据取消订阅。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancelTicket(String ticket) {
        // 1. 从退订票据定位订阅，先确定需要锁定的用户。
String raw = subscriptionTicketStore.read("unsubscribe", ticket);
SubscriptionUnsubscribe value = unsubscribe(raw);
        BlogRssSubscription located = subscriptionMapper.selectById(value.getSubscriptionId());
        if (located == null) {
            throw SubscriptionTicketStore.invalid();
        }

        // 2. 先锁用户再锁订阅，核对邮箱、验证时间、订阅时间和投递轮次。
        userMapper.lockById(located.getUserId());
        BlogRssSubscription row = subscriptionMapper.lockById(value.getSubscriptionId());
        if (row == null || !Objects.equals(row.getEmail(), value.getEmail())
                || !Objects.equals(row.getVerifiedAt(), value.getVerifiedAt())
                || !Objects.equals(row.getSubscribeTime(), value.getSubscribeTime()) || value.getRound() == null
                || !Objects.equals(subscriptionTicketStore.deliveryRound(value.getSubscriptionId()), value.getRound())
                || !List.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.UNSUBSCRIBED).contains(row.getStatus())) {
            throw SubscriptionTicketStore.invalid();
        }

        // 3. 同一轮的链接可以重复使用，已退订时不再写入。
        cancel(row);
    }

    /**
     * 分页查询订阅。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogRssSubscription> listSubscriptions(SubscriptionQueryDTO query) {
        requireAdmin("query");
        Page<BlogRssSubscription> page = new Page<>(query.getPage(), query.getPageSize());
        Long userId = IdUtils.parse(query.getUserId());
        IPage<BlogRssSubscription> result = subscriptionMapper.subscriptionPage(page, query, userId);
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询订阅详情及版本。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<BlogRssSubscription> detail(long id) {
        requireAdmin("query");
        BlogRssSubscription row = subscriptionMapper.selectById(id);
        required(row);
        return profile(row);
    }

    /**
     * 批量删除订阅，先锁住全部所属用户并检查权限和版本，再统一删除。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:rss", permission = "blog:rss:delete")
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 核对删除权限，按用户 ID 升序锁住操作者和全部订阅者。
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        lockBatchUsers(sorted, "delete");

        // 2. 按订阅 ID 升序加锁，复核权限并检查每条订阅的版本。
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            BlogRssSubscription row = lockAdmin(id, "delete");
            RevisionUtils.check(profile(row).getRevision(), revision);
        }

        // 3. 整批校验通过后再删除，避免只删除部分订阅。
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            subscriptionMapper.deleteById(id);
        }
    }

    /**
     * 批量修改订阅状态，先锁住全部所属用户并检查权限和版本，第二轮直接复用已加锁实体更新状态及邮件轮次。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:rss", permission = "blog:rss:update")
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 核对修改权限，按用户 ID 升序锁住操作者和全部订阅者。
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        lockBatchUsers(sorted, "update");

        // 2. 逐条锁定订阅并检查版本，启用前还要确认用户仍在使用已验证的邮箱。
        Map<Long, BlogRssSubscription> lockedRows = new LinkedHashMap<>();
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            BlogRssSubscription row = lockAdmin(id, "update");
            RevisionUtils.check(profile(row).getRevision(), revision);
            if (status == SubscriptionStatus.ACTIVE) {
                requireVerifiedCurrentEmail(row);
            }
            lockedRows.put(id, row);
        }

        // 3. 使用已锁定的记录更新状态和投递轮次，按请求顺序返回版本。
        Map<Long, String> versions = new HashMap<>();
        for (Map.Entry<Long, BlogRssSubscription> entry : lockedRows.entrySet()) {
            ResourceVersion<BlogRssSubscription> updated = applyStatusChange(entry.getValue(), status);
            versions.put(entry.getKey(), updated.getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /**
     * 更新已锁定的订阅，重新启用时开始新一轮投递，状态不变时只回查版本。
     */
    private ResourceVersion<BlogRssSubscription> applyStatusChange(BlogRssSubscription row, int status) {
        if (row.getStatus() != status) {
            if (status == SubscriptionStatus.UNSUBSCRIBED) {
                cancel(row);
            } else {
                row.setStatus(SubscriptionStatus.ACTIVE);
                row.setSubscribeTime(now());
                row.setUnsubscribeTime(null);
                subscriptionTicketStore.newDeliveryRound(row.getSubscriptionId());
                subscriptionMapper.replace(row);
            }
        }
        BlogRssSubscription saved = subscriptionMapper.selectById(row.getSubscriptionId());
        return profile(saved);
    }

    /** 后台只能启用当前账号仍在使用且已验证的邮箱。 */
    private void requireVerifiedCurrentEmail(BlogRssSubscription row) {
        SysUser user = userMapper.selectById(row.getUserId());
        String email = user.getEmail();
        if (row.getVerifiedAt() == null || user.getStatus() != EnabledStatus.ENABLED || email == null
                || !row.getEmail().equals(email.strip().toLowerCase(Locale.ROOT))) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, CommunityMessages.SUBSCRIBER_UNAVAILABLE);
        }
    }

    /**
     * 锁定订阅，每次等用户锁或订阅锁后都要复核会话及管理全部订阅的权限。
     */
    private BlogRssSubscription lockAdmin(long id, String operation) {
        requireAdmin(operation);
        BlogRssSubscription located = required(subscriptionMapper.selectById(id));
        Set<Long> ids = new TreeSet<>();
        ids.add(sessionManager.currentUserId());
        ids.add(located.getUserId());
        for (long user : ids) {
            userMapper.lockById(user);
            requireAdmin(operation);
        }
        BlogRssSubscription row = subscriptionMapper.lockById(id);
        requireAdmin(operation);
        return required(row);
    }

    /**
     * 取消订阅，已退订时不再修改时间，重复使用旧链接仍返回成功。
     */
    private void cancel(BlogRssSubscription row) {
        if (row.getStatus() != SubscriptionStatus.UNSUBSCRIBED) {
            row.setStatus(SubscriptionStatus.UNSUBSCRIBED);
            row.setUnsubscribeTime(now());
            subscriptionMapper.replace(row);
        }
    }

    /**
     * 本人查询不额外要求后台权限，写入仍检查独立前台权限。
     */
    private long requireMember(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        if (operation != null) {
            authorizationProvider.requireScope(actor, "blog:rss:" + operation);
        }
        return actor;
    }

    /**
     * 检查本次操作的 ALL 范围，只使用实际授予该权限的角色。
     */
    private void requireAdmin(String operation) {
        long actor = requireMember(null);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "blog:rss:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 解析订阅确认票据，数据格式错误时按票据无效处理，不返回原始 JSON。
     */
    private SubscriptionConfirmation confirmation(String raw) {
        try {
            return jsonMapper.readValue(raw, SubscriptionConfirmation.class);
        } catch (JacksonException error) {
            throw SubscriptionTicketStore.invalid();
        }
    }

    /**
     * 读取退订票据，只从专用的 Redis 键中取数据。
     */
    private SubscriptionUnsubscribe unsubscribe(String raw) {
        try {
            return jsonMapper.readValue(raw, SubscriptionUnsubscribe.class);
        } catch (JacksonException error) {
            throw SubscriptionTicketStore.invalid();
        }
    }

    /**
     * 返回本人订阅信息，排除用户 ID 和邮件票据。
     */
    private SubscriptionVO view(BlogRssSubscription row) {
        return row == null ? null : SubscriptionVO.builder()
                .subscriptionId(row.getSubscriptionId())
                .email(row.getEmail())
                .status(row.getStatus())
                .verifiedAt(row.getVerifiedAt())
                .subscribeTime(row.getSubscribeTime())
                .unsubscribeTime(row.getUnsubscribeTime())
                .createTime(row.getCreateTime())
                .updateTime(row.getUpdateTime())
                .build();
    }

    /**
     * 检查订阅是否存在，调用前先检查权限。
     */
    private BlogRssSubscription required(BlogRssSubscription row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, CommunityMessages.SUBSCRIPTION_NOT_FOUND);
        }
        return row;
    }

    /**
     * 计算订阅版本，包含订阅相关时间和状态，不包含审计时间。
     */
    private ResourceVersion<BlogRssSubscription> profile(BlogRssSubscription row) {
        String canonical = jsonMapper.writeValueAsString(Arrays.asList(row.getUserId(), row.getEmail(), row.getStatus(),
                row.getVerifiedAt(), row.getSubscribeTime(), row.getUnsubscribeTime()));
        String revision = "\"" + TokenUtils.digest(canonical) + "\"";
        return new ResourceVersion<>(row, revision);
    }

    /**
     * 获取 UTC 毫秒时间，与数据库和票据保持相同精度。
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 订阅申请结果，只用于提交后发送邮件，不把票据直接返回给客户端。
     */
    private record Application(BlogRssSubscription row, String ticket) {

    }

    /**
     * 批量操作先查权限，再按用户 id 升序锁住操作者和所有订阅者。
     */
    private void lockBatchUsers(List<BatchItemDTO> items, String operation) {
        requireAdmin(operation);
        Set<Long> userIds = new TreeSet<>();
        userIds.add(sessionManager.currentUserId());
        for (BatchItemDTO item : items) {
            long subscriptionId = IdUtils.parse(item.getId());
            BlogRssSubscription row = subscriptionMapper.selectById(subscriptionId);
            required(row);
            userIds.add(row.getUserId());
        }
        for (long id : userIds) {
            userMapper.lockById(id);
        }
    }
}
