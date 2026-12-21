package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.SubscriptionQueryDTO;
import com.xuan.dto.SubscriptionWriteDTO;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.entity.SysUser;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.service.EmailService;
import com.xuan.service.ISubscriptionService;
import com.xuan.service.IUserService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.SubscriptionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** 邮件订阅服务实现类，处理申请、确认、退订和后台管理。 */
@Service
@RequiredArgsConstructor
public class SubscriptionServiceImpl implements ISubscriptionService {

    private final SubscriptionMapper subscriptionMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final AdminGuard adminGuard;
    private final SessionUtils sessionUtils;
    private final StringRedisTemplate redis;
    private final AuthProperties auth;
    private final EmailService notifier;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /** 查询本人订阅。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SubscriptionVO own() {
        long userId = requireMember(null);
        BlogRssSubscription row = subscriptionMapper.byUser(userId);
        return view(row);
    }

    /** 申请订阅并发送确认邮件。 */
    @Override
    @Transactional
    public SubscriptionVO request(SubscriptionWriteDTO request) {
        long actor = requireMember("subscribe");
        SysUser user = userMapper.selectById(actor);
        BlogRssSubscription row = subscriptionMapper.byUser(actor);
        String email = user == null ? null : user.getEmail();
        if (email == null || email.isBlank()) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.ACCOUNT_EMAIL_REQUIRED);
        }
        email = email.strip().toLowerCase(Locale.ROOT);
        if (!email.equals(request.getEmail())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.SUBSCRIPTION_EMAIL_MISMATCH);
        }
        if (row != null && row.getStatus() == StatusConstant.SUBSCRIPTION_ACTIVE && row.getEmail().equals(email)) {
            return view(row);
        }

        // 新建或重置待确认订阅，换邮箱后必须重新验证。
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
            save(row);
        }

        BlogRssSubscription saved = subscriptionMapper.selectById(row.getSubscriptionId());
        notifier.confirmAfterCommit(saved);
        return view(saved);
    }

    /** 只以邮件票据为凭据，账号状态和当前邮箱由数据库同时核对。 */
    @Override
    @Transactional
    public SubscriptionVO confirm(String ticket) {
        String raw = consumeConfirmation(ticket);
        var value = readTicket(raw, Confirmation.class);
        if (subscriptionMapper.activate(value.userId(), value.subscriptionId(), value.email(),
                value.requestedAt(), now()) != 1) {
            throw invalid();
        }
        return view(subscriptionMapper.selectById(value.subscriptionId()));
    }

    /** 取消本人订阅。 */
    @Override
    @Transactional
    public void cancelOwn() {
        long actor = requireMember("unsubscribe");
        BlogRssSubscription row = subscriptionMapper.byUser(actor);
        if (row != null) {
            cancel(row);
        }
    }

    /** 根据邮件票据取消订阅。 */
    @Override
    @Transactional
    public void cancelTicket(String ticket) {
        String raw = readUnsubscribe(ticket);
        var value = readTicket(raw, Unsubscribe.class);
        BlogRssSubscription row = subscriptionMapper.selectById(value.subscriptionId());
        if (row == null || !Objects.equals(row.getEmail(), value.email())
                || !Objects.equals(row.getVerifiedAt(), value.verifiedAt())
                || !Objects.equals(row.getSubscribeTime(), value.subscribeTime())
                || !List.of(StatusConstant.SUBSCRIPTION_ACTIVE, StatusConstant.SUBSCRIPTION_UNSUBSCRIBED).contains(row.getStatus())) {
            throw invalid();
        }
        cancel(row);
    }

    /** 分页查询订阅。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogRssSubscription> listSubscriptions(SubscriptionQueryDTO query) {
        requireAdmin("query");
        Page<BlogRssSubscription> page = new Page<>(query.getPage(), query.getPageSize());
        Long userId = IdUtils.parse(query.getUserId());
        IPage<BlogRssSubscription> result = subscriptionMapper.subscriptionPage(page, query, userId);
        return PageResult.from(result);
    }

    /** 根据 ID 查询订阅详情。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BlogRssSubscription detail(long id) {
        requireAdmin("query");
        BlogRssSubscription row = subscriptionMapper.selectById(id);
        required(row);
        return row;
    }

    /** 批量删除订阅，检查全站权限，再统一删除。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:rss", permission = "blog:rss:delete")
    public void deleteBatch(List<String> items) {
        requireAdmin("delete");
        List<Long> ids = BatchUtils.ids(items);
        BatchUtils.requireCount(ids, subscriptionMapper.deleteByIds(ids), MessageConstant.SUBSCRIPTION_NOT_FOUND);
    }

    /** 验证整批订阅后再修改状态。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:rss", permission = "blog:rss:update")
    public void changeStatusBatch(List<String> items, int status) {
        requireAdmin("update");
        List<Long> ids = BatchUtils.ids(items);
        List<BlogRssSubscription> rows = subscriptionMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.SUBSCRIPTION_NOT_FOUND);
        for (BlogRssSubscription row : rows) {
            if (status == StatusConstant.SUBSCRIPTION_ACTIVE) {
                requireVerifiedCurrentEmail(row);
            }
            applyStatusChange(row, status);
        }
    }

    private void applyStatusChange(BlogRssSubscription row, int status) {
        if (status == StatusConstant.SUBSCRIPTION_UNSUBSCRIBED) {
            cancel(row);
        } else if (row.getStatus() != status) {
            row.setStatus(StatusConstant.SUBSCRIPTION_ACTIVE);
            row.setSubscribeTime(now());
            row.setUnsubscribeTime(null);
            save(row);
        }
    }

    private void save(BlogRssSubscription row) {
        if (subscriptionMapper.replace(row) != 1) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.SUBSCRIBER_UNAVAILABLE);
        }
    }

    /** 后台只能启用当前账号仍在使用且已验证的邮箱。 */
    private void requireVerifiedCurrentEmail(BlogRssSubscription row) {
        SysUser user = userMapper.selectById(row.getUserId());
        String email = user == null ? null : user.getEmail();
        if (row.getVerifiedAt() == null || user == null || user.getStatus() != StatusConstant.ENABLED || email == null
                || !row.getEmail().equals(email.strip().toLowerCase(Locale.ROOT))) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.SUBSCRIBER_UNAVAILABLE);
        }
    }

    /** 取消订阅，已退订时不再修改时间，重复使用旧链接仍返回成功。 */
    private void cancel(BlogRssSubscription row) {
        if (row.getStatus() != StatusConstant.SUBSCRIPTION_UNSUBSCRIBED) {
            row.setStatus(StatusConstant.SUBSCRIPTION_UNSUBSCRIBED);
            row.setUnsubscribeTime(now());
            save(row);
        }
    }

    /** 本人查询不额外要求后台权限，写入仍检查独立前台权限。 */
    private long requireMember(String operation) {
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);
        if (operation != null) {
            authorizationProvider.requireScope(actor, "blog:rss:" + operation);
        }
        return actor;
    }

    /** 确认当前账号具有全站订阅管理权限，返回已核验的操作者 ID。 */
    private long requireAdmin(String operation) {
        return adminGuard.requireAll("blog:rss:" + operation);
    }

    /** 票据格式错误时不返回原始内容。 */
    private <T> T readTicket(String raw, Class<T> type) {
        try {
            return jsonMapper.readValue(raw, type);
        } catch (JacksonException error) {
            throw invalid();
        }
    }

    /** 返回本人订阅信息，排除用户 ID 和邮件票据。 */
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

    /** 检查订阅是否存在，调用前先检查权限。 */
    private BlogRssSubscription required(BlogRssSubscription row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.SUBSCRIPTION_NOT_FOUND);
        }
        return row;
    }

    /** 获取 UTC 毫秒时间，与数据库和票据保持相同精度。 */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    public record Confirmation(long userId, long subscriptionId, String email, LocalDateTime requestedAt) {
    }

    public record Unsubscribe(long subscriptionId, String email, LocalDateTime verifiedAt, LocalDateTime subscribeTime) {
    }

    /** 确认票据只允许一次删除成功，兼容没有 GETDEL 的 Redis 版本。 */
    String consumeConfirmation(String ticket) {
        String key = ticketKey(auth, "confirm", ticket);
        String value = read(key);
        if (!Boolean.TRUE.equals(redis.delete(key))) {
            throw invalid();
        }
        return value;
    }

    String readUnsubscribe(String ticket) {
        return read(ticketKey(auth, "unsubscribe", ticket));
    }

    private String read(String key) {
        String value = redis.opsForValue().get(key);
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    static String ticketKey(AuthProperties auth, String kind, String ticket) {
        if (ticket == null || !ticket.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }
        return auth.getRedisPrefix() + "subscription:" + kind + ":" + TokenUtils.digest(ticket);
    }

    private static BusinessException invalid() {
        return new BusinessException(400, "SUBSCRIPTION_TICKET_INVALID", MessageConstant.SUBSCRIPTION_TICKET_INVALID);
    }
}
