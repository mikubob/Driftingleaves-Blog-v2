package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.client.MailClient;
import com.xuan.constant.CommunityMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.StatusConstant;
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
import com.xuan.security.AdminGuard;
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
    private final AdminGuard adminGuard;
    private final SessionManager sessionManager;
    private final SubscriptionTicketStore subscriptionTicketStore;
    private final MailClient mailClient;
    private final MailProperties mailProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final PlatformTransactionManager transactions;

    /**
     * 查询本人订阅。
     *
     * @return 本人订阅资料，未申请时为 null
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
     *
     * @param request 订阅请求参数
     * @return 当前订阅资料及确认状态
     */
    @Override
    public SubscriptionVO request(SubscriptionWriteDTO request) {
        // 1. 先检查本人订阅权限，再在短事务中保存申请并签发确认票据。
        long actor = requireMember("subscribe");
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        Application application = transaction.execute(status -> applySubscription(actor, request));

        // 2. 待确认记录提交后再发邮件，SMTP 失败返回 503，用户可以重新申请确认信。
        if (application.ticket() != null) {
            String url = mailProperties.getConfirmUrl() + "#confirmTicket=" + application.ticket();
            mailClient.send(application.row().getEmail(), "确认邮件订阅", "请登录发起申请的本站账号，并在固定完成页确认：\n"
                    + url + "\n链接24小时内有效。未申请可忽略。", EmailTemplateUtils.subscriptionConfirmation(url));
        }
        return view(application.row());
    }

    /** 在申请事务内锁定账号和订阅，复核邮箱后签发本轮确认票据。 */
    private Application applySubscription(long actor, SubscriptionWriteDTO request) {
        // 1. 每次等锁后都复核会话和订阅权限。
        SysUser user = userMapper.lockById(actor);
        requireMember("subscribe");
        BlogRssSubscription row = subscriptionMapper.lockByUser(actor);
        requireMember("subscribe");

        // 2. 申请邮箱必须与账号邮箱一致，已生效的同邮箱订阅无需重发确认信。
        String email = user.getEmail();
        if (email == null || email.isBlank()) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT,
                    CommunityMessages.ACCOUNT_EMAIL_REQUIRED);
        }
        email = email.strip().toLowerCase(Locale.ROOT);
        if (!email.equals(request.getEmail())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    CommunityMessages.SUBSCRIPTION_EMAIL_MISMATCH);
        }
        if (row != null && row.getStatus() == StatusConstant.SUBSCRIPTION_ACTIVE && row.getEmail().equals(email)) {
            return new Application(row, null);
        }

        // 3. 新建或重置待确认订阅，换邮箱后必须重新验证。
        boolean create = row == null;
        if (create) {
            row = new BlogRssSubscription();
            row.setUserId(actor);
        }
        row.setEmail(email);
        row.setStatus(StatusConstant.SUBSCRIPTION_PENDING);
        row.setVerifiedAt(null);
        row.setSubscribeTime(null);
        row.setUnsubscribeTime(null);
        if (create) {
            subscriptionMapper.insert(row);
        } else {
            subscriptionMapper.replace(row);
        }

        // 4. 更新投递轮次使旧退订链接失效，再签发本次申请的确认票据。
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
    }

    /**
     * 确认邮箱并激活订阅。
     *
     * @param ticket 邮件中的一次性确认票据
     * @return 已激活的订阅资料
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
        if (row == null || row.getStatus() != StatusConstant.SUBSCRIPTION_PENDING
                || value.getUserId() != actor || value.getSubscriptionId() != row.getSubscriptionId()
                || !value.getEmail().equals(row.getEmail()) || user.getEmail() == null
                || !row.getEmail().equals(user.getEmail().strip().toLowerCase(Locale.ROOT))) {
            throw SubscriptionTicketStore.invalid();
        }
        subscriptionTicketStore.consume(ticket, actor, value.getRound(), raw);

        // 3. 确认后激活订阅并更新投递轮次，旧退订票据不能影响本轮订阅。
        row.setStatus(StatusConstant.SUBSCRIPTION_ACTIVE);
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
     *
     * @param ticket 邮件中的退订票据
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
                || !List.of(StatusConstant.SUBSCRIPTION_ACTIVE, StatusConstant.SUBSCRIPTION_UNSUBSCRIBED).contains(row.getStatus())) {
            throw SubscriptionTicketStore.invalid();
        }

        // 3. 同一轮的链接可以重复使用，已退订时不再写入。
        cancel(row);
    }

    /**
     * 分页查询订阅。
     *
     * @param query 分页与筛选条件
     * @return 订阅分页结果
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
     *
     * @param id 订阅 ID
     * @return 订阅详情及其版本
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
     *
     * @param items 目标订阅 ID 和对应版本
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
            lockAdmin(item, "delete");
        }

        // 3. 整批校验通过后再删除，避免只删除部分订阅。
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            subscriptionMapper.deleteById(id);
        }
    }

    /**
     * 批量修改订阅状态，先锁住全部所属用户并检查权限和版本，第二轮直接复用已加锁实体更新状态及邮件轮次。
     *
     * @param items 目标订阅 ID 和对应版本
     * @param status 目标订阅状态
     * @return 按请求顺序排列的订阅版本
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
            BlogRssSubscription row = lockAdmin(item, "update");
            if (status == StatusConstant.SUBSCRIPTION_ACTIVE) {
                requireVerifiedCurrentEmail(row);
            }
            lockedRows.put(row.getSubscriptionId(), row);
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
        if (status == StatusConstant.SUBSCRIPTION_UNSUBSCRIBED) {
            cancel(row);
        } else if (row.getStatus() != status) {
            row.setStatus(StatusConstant.SUBSCRIPTION_ACTIVE);
            row.setSubscribeTime(now());
            row.setUnsubscribeTime(null);
            subscriptionTicketStore.newDeliveryRound(row.getSubscriptionId());
            subscriptionMapper.replace(row);
        }
        BlogRssSubscription saved = subscriptionMapper.selectById(row.getSubscriptionId());
        return profile(saved);
    }

    /** 后台只能启用当前账号仍在使用且已验证的邮箱。 */
    private void requireVerifiedCurrentEmail(BlogRssSubscription row) {
        SysUser user = userMapper.selectById(row.getUserId());
        String email = user.getEmail();
        if (row.getVerifiedAt() == null || user.getStatus() != StatusConstant.ENABLED || email == null
                || !row.getEmail().equals(email.strip().toLowerCase(Locale.ROOT))) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT,
                    CommunityMessages.SUBSCRIBER_UNAVAILABLE);
        }
    }

    /**
     * 按用户 ID 顺序加锁，每次等锁后复核全站权限，最后在订阅行锁内检查版本。
     */
    private BlogRssSubscription lockAdmin(BatchItemDTO item, String operation) {
        // 1. 定位订阅并收集相关账号
        long id = IdUtils.parse(item.getId());
        long actor = requireAdmin(operation);
        BlogRssSubscription located = required(subscriptionMapper.selectById(id));
        Set<Long> ids = new TreeSet<>();
        ids.add(actor);
        ids.add(located.getUserId());
        // 2. 按编号顺序锁定账号
        for (long user : ids) {
            userMapper.lockById(user);
            requireAdmin(operation);
        }
        // 3. 锁定订阅后复核权限和版本
        BlogRssSubscription row = subscriptionMapper.lockById(id);
        requireAdmin(operation);
        required(row);
        RevisionUtils.check(profile(row).getRevision(), item.getRevision());
        return row;
    }

    /**
     * 取消订阅，已退订时不再修改时间，重复使用旧链接仍返回成功。
     */
    private void cancel(BlogRssSubscription row) {
        if (row.getStatus() != StatusConstant.SUBSCRIPTION_UNSUBSCRIBED) {
            row.setStatus(StatusConstant.SUBSCRIPTION_UNSUBSCRIBED);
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
     * 确认当前账号具有全站订阅管理权限，返回已核验的操作者 ID。
     */
    private long requireAdmin(String operation) {
        return adminGuard.requireAll("blog:rss:" + operation);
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
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                    CommunityMessages.SUBSCRIPTION_NOT_FOUND);
        }
        return row;
    }

    /**
     * 计算订阅版本，包含订阅相关时间和状态，不包含审计时间。
     */
    private ResourceVersion<BlogRssSubscription> profile(BlogRssSubscription row) {
        String canonical = jsonMapper.writeValueAsString(Arrays.asList(row.getUserId(), row.getEmail(), row.getStatus(),
                row.getVerifiedAt(), row.getSubscribeTime(), row.getUnsubscribeTime()));
        String revision = RevisionUtils.formatDigest(canonical);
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
     * 批量操作先查权限，再按用户 ID 升序锁住操作者和所有订阅者。
     */
    private void lockBatchUsers(List<BatchItemDTO> items, String operation) {
        // 1. 汇集操作人和订阅所属用户
        long actor = requireAdmin(operation);
        Set<Long> userIds = new TreeSet<>();
        userIds.add(actor);
        for (BatchItemDTO item : items) {
            long subscriptionId = IdUtils.parse(item.getId());
            BlogRssSubscription row = subscriptionMapper.selectById(subscriptionId);
            required(row);
            userIds.add(row.getUserId());
        }
        // 2. 按统一顺序锁定相关账号
        for (long id : userIds) {
            userMapper.lockById(id);
        }
    }
}
