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

/**
 * 邮件订阅服务实现类
 * 通过一次性票据确认订阅或退订，写入时核对账号状态和当前绑定的邮箱。
 */
@Service
@RequiredArgsConstructor
public class SubscriptionServiceImpl implements ISubscriptionService {

    /**
     * 邮件订阅数据访问层
     */
    private final SubscriptionMapper subscriptionMapper;

    /**
     * 用户数据访问层
     */
    private final UserMapper userMapper;

    /**
     * 用户服务（用于校验当前登录用户状态）
     */
    private final IUserService userService;

    /**
     * 授权能力校验组件
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 会话管理工具类
     */
    private final SessionUtils sessionUtils;

    /**
     * Redis 字符串操作模板（用于存储和核销订阅确认及退订票据）
     */
    private final StringRedisTemplate redis;

    /**
     * 认证与 Redis 键前缀配置属性
     */
    private final AuthProperties auth;

    /**
     * 邮件通知服务（在事务提交后发送确认邮件）
     */
    private final EmailService notifier;

    /**
     * JSON 序列化与反序列化工具
     */
    private final JsonMapper jsonMapper;

    /**
     * 系统时钟（统一按 UTC 毫秒精度生成时间戳）
     */
    private final Clock clock;

    /**
     * 查询当前登录用户本人的订阅状态
     * 在只读事务内校验活跃会话，仅返回对外安全的订阅视图。
     *
     * @return 本人订阅信息视图，未订阅过时返回 null
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SubscriptionVO own() {
        long userId = requireMember(null);
        BlogRssSubscription row = subscriptionMapper.byUser(userId);
        return view(row);
    }

    /**
     * 申请博客邮件订阅并发送确认邮件
     * 核对订阅邮箱必须与账号当前绑定邮箱一致；已对同邮箱生效的订阅幂等返回，其余情况重置为待确认并在提交后发信。
     *
     * @param request 订阅申请参数（包含待订阅邮箱）
     * @return 订阅记录视图
     */
    @Override
    @Transactional
    public SubscriptionVO request(SubscriptionWriteDTO request) {
        // 1. 校验前台订阅权限并加载当前账号及已有订阅记录
        long actor = requireMember("subscribe");
        SysUser user = userMapper.selectById(actor);
        BlogRssSubscription row = subscriptionMapper.byUser(actor);

        // 2. 校验账号已绑定邮箱且与本次提交的订阅邮箱一致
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

        // 3. 若当前邮箱已经处于已生效订阅状态，直接幂等返回
        if (row != null && row.getStatus() == StatusConstant.SUBSCRIPTION_ACTIVE && row.getEmail().equals(email)) {
            return view(row);
        }

        // 4. 新建或重置为待确认订阅，更换邮箱后必须重新完成验证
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

        // 5. 回查最新记录并注册事务提交后的确认邮件发送任务
        BlogRssSubscription saved = subscriptionMapper.selectById(row.getSubscriptionId());
        notifier.confirmAfterCommit(saved);
        return view(saved);
    }

    /**
     * 通过邮件确认票据激活订阅
     * 仅凭一次性邮件票据核验，账号启用状态与当前绑定邮箱由数据库激活 SQL 同时核对。
     *
     * @param ticket 邮件中的确认票据
     * @return 激活后的订阅信息视图
     */
    @Override
    @Transactional
    public SubscriptionVO confirm(String ticket) {
        // 1. 一次性核销确认票据并反序列化票据载荷
        String raw = consumeConfirmation(ticket);
        var value = readTicket(raw, Confirmation.class);

        // 2. 在数据库中原子核对用户状态、当前邮箱及申请时间并激活订阅
        if (subscriptionMapper.activate(value.userId(), value.subscriptionId(), value.email(),
                value.requestedAt(), now()) != 1) {
            throw invalid();
        }

        // 3. 回查激活后的订阅记录并返回脱敏视图
        return view(subscriptionMapper.selectById(value.subscriptionId()));
    }

    /**
     * 取消当前登录用户本人的邮件订阅
     * 若尚未存在订阅记录则直接静默成功。
     */
    @Override
    @Transactional
    public void cancelOwn() {
        long actor = requireMember("unsubscribe");
        BlogRssSubscription row = subscriptionMapper.byUser(actor);
        if (row != null) {
            cancel(row);
        }
    }

    /**
     * 根据退订邮件中的票据取消订阅
     * 校验票据中的邮箱、验证时间、订阅时间与当前记录完全匹配，避免旧周期票据误退订新订阅。
     *
     * @param ticket 邮件中的退订票据
     */
    @Override
    @Transactional
    public void cancelTicket(String ticket) {
        // 1. 读取并解析退订票据载荷
        String raw = readUnsubscribe(ticket);
        var value = readTicket(raw, Unsubscribe.class);

        // 2. 查询订阅记录并逐项核对所属邮箱、验证时间、订阅时间与合法状态
        BlogRssSubscription row = subscriptionMapper.selectById(value.subscriptionId());
        if (row == null || !Objects.equals(row.getEmail(), value.email())
                || !Objects.equals(row.getVerifiedAt(), value.verifiedAt())
                || !Objects.equals(row.getSubscribeTime(), value.subscribeTime())
                || !List.of(StatusConstant.SUBSCRIPTION_ACTIVE, StatusConstant.SUBSCRIPTION_UNSUBSCRIBED).contains(row.getStatus())) {
            throw invalid();
        }

        // 3. 执行幂等退订操作
        cancel(row);
    }

    /**
     * 分页查询后台邮件订阅列表
     * 需具备全站订阅查询权限，支持按用户 ID、邮箱与状态筛选。
     *
     * @param query 分页与筛选参数
     * @return 后台订阅分页结果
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
     * 根据 ID 查询后台订阅详情
     * 需具备全站订阅查询权限，记录不存在时抛出 404 异常。
     *
     * @param id 订阅记录 ID
     * @return 订阅记录实体
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BlogRssSubscription detail(long id) {
        requireAdmin("query");
        BlogRssSubscription row = subscriptionMapper.selectById(id);
        required(row);
        return row;
    }

    /**
     * 批量删除邮件订阅记录
     * 先校验全站删除权限，再统一删除并校验实际删除条数与请求一致，否则整批回滚。
     *
     * @param items 选中的订阅 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:rss", permission = "blog:rss:delete")
    public void deleteBatch(List<String> items) {
        requireAdmin("delete");
        List<Long> ids = BatchUtils.ids(items);
        BatchUtils.requireCount(ids, subscriptionMapper.deleteByIds(ids), MessageConstant.SUBSCRIPTION_NOT_FOUND);
    }

    /**
     * 批量修改邮件订阅状态
     * 先验证全站更新权限与整批目标存在性；恢复为生效状态时，逐条检查账号启用且邮箱已验证一致。
     *
     * @param items 选中的订阅 ID 字符串列表
     * @param status 目标订阅状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:rss", permission = "blog:rss:update")
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验全站更新权限并确认整批订阅记录均存在
        requireAdmin("update");
        List<Long> ids = BatchUtils.ids(items);
        List<BlogRssSubscription> rows = subscriptionMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.SUBSCRIPTION_NOT_FOUND);

        // 2. 逐条执行状态切换；启用订阅前必须核实账号与已验证邮箱仍然有效
        for (BlogRssSubscription row : rows) {
            if (status == StatusConstant.SUBSCRIPTION_ACTIVE) {
                requireVerifiedCurrentEmail(row);
            }
            applyStatusChange(row, status);
        }
    }

    /**
     * 按目标状态更新单条订阅记录
     * 退订复用幂等取消逻辑；启用时记录生效时间并清空退订时间。
     *
     * @param row 待更新的订阅实体
     * @param status 目标订阅状态
     */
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

    /**
     * 持久化订阅记录变更
     * 更新影响行数不为 1 时说明记录状态冲突或已被并发修改，抛出冲突异常以回滚事务。
     *
     * @param row 待保存的订阅实体
     */
    private void save(BlogRssSubscription row) {
        if (subscriptionMapper.replace(row) != 1) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.SUBSCRIBER_UNAVAILABLE);
        }
    }

    /**
     * 校验订阅对应的账号与邮箱是否允许后台启用
     * 后台只能启用已经过邮件验证、所属账号处于启用状态，且订阅邮箱仍等于账号当前绑定邮箱的记录。
     *
     * @param row 待启用的订阅实体
     */
    private void requireVerifiedCurrentEmail(BlogRssSubscription row) {
        // 1. 查询订阅归属用户并提取其当前邮箱
        SysUser user = userMapper.selectById(row.getUserId());
        String email = user == null ? null : user.getEmail();

        // 2. 核对验证标记、账号状态及邮箱一致性，任一不满足则拒绝启用
        if (row.getVerifiedAt() == null || user == null || user.getStatus() != StatusConstant.ENABLED || email == null
                || !row.getEmail().equals(email.strip().toLowerCase(Locale.ROOT))) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.SUBSCRIBER_UNAVAILABLE);
        }
    }

    /**
     * 将订阅记录标记为已退订
     * 若记录原本已处于退订状态则保持原退订时间不变，确保重复点击旧退订链接幂等成功。
     *
     * @param row 待退订的订阅实体
     */
    private void cancel(BlogRssSubscription row) {
        if (row.getStatus() != StatusConstant.SUBSCRIPTION_UNSUBSCRIBED) {
            row.setStatus(StatusConstant.SUBSCRIPTION_UNSUBSCRIBED);
            row.setUnsubscribeTime(now());
            save(row);
        }
    }

    /**
     * 校验前台会员身份与活跃会话
     * 本人只读查询不要求额外权限，订阅或退订写入仍须核验对应的前台功能权限。
     *
     * @param operation 前台操作权限后缀（如 subscribe、unsubscribe），查询时传 null
     * @return 当前已核验的登录用户 ID
     */
    private long requireMember(String operation) {
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);
        if (operation != null) {
            authorizationProvider.requireScope(actor, "blog:rss:" + operation);
        }
        return actor;
    }

    /**
     * 校验当前操作者具备全站订阅管理权限
     *
     * @param operation 后台操作权限后缀（如 query、update、delete）
     * @return 已核验的管理员用户 ID
     */
    private long requireAdmin(String operation) {
        return adminGuard.requireAll("blog:rss:" + operation);
    }

    /**
     * 反序列化邮件票据 JSON 内容
     * 票据内容损坏或格式不合法时统一抛出无效票据异常，不泄露原始载荷。
     *
     * @param raw Redis 中保存的原始票据 JSON 字符串
     * @param type 目标票据载荷类型
     * @param <T> 票据载荷泛型
     * @return 反序列化后的票据对象
     */
    private <T> T readTicket(String raw, Class<T> type) {
        try {
            return jsonMapper.readValue(raw, type);
        } catch (JacksonException error) {
            throw invalid();
        }
    }

    /**
     * 将订阅实体转换为本人查看的脱敏视图
     * 仅返回订阅状态、邮箱及时间字段，排除内部用户 ID 与邮件票据信息。
     *
     * @param row 订阅实体，可为 null
     * @return 订阅视图对象，入参为 null 时返回 null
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
     * 确认订阅记录存在
     * 调用前须先完成权限校验，不存在时抛出 404 业务异常。
     *
     * @param row 数据库查询得到的订阅实体
     * @return 已确认存在的订阅实体
     */
    private BlogRssSubscription required(BlogRssSubscription row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.SUBSCRIPTION_NOT_FOUND);
        }
        return row;
    }

    /**
     * 获取当前 UTC 毫秒精度时间戳
     * 与数据库列精度及邮件票据时间保持一致，避免截断误差导致核对失败。
     *
     * @return 截断至毫秒的 UTC 本地日期时间
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 订阅确认邮件票据载荷
     *
     * @param userId 申请订阅的用户 ID
     * @param subscriptionId 订阅记录 ID
     * @param email 待确认的规范化邮箱地址
     * @param requestedAt 本次订阅申请时间（用于防止旧确认邮件覆盖新申请）
     */
    public record Confirmation(long userId, long subscriptionId, String email, LocalDateTime requestedAt) {
    }

    /**
     * 订阅退订邮件票据载荷
     *
     * @param subscriptionId 订阅记录 ID
     * @param email 对应的规范化邮箱地址
     * @param verifiedAt 该次订阅的邮箱验证时间
     * @param subscribeTime 该次订阅的生效时间
     */
    public record Unsubscribe(long subscriptionId, String email, LocalDateTime verifiedAt, LocalDateTime subscribeTime) {
    }

    /**
     * 一次性读取并删除订阅确认票据
     * 仅允许删除成功的一次请求通过校验，兼容不支持 GETDEL 命令的 Redis 版本。
     *
     * @param ticket 原始确认票据字符串
     * @return Redis 中存储的确认票据 JSON 内容
     */
    String consumeConfirmation(String ticket) {
        // 1. 构造票据 Redis 键并读取载荷内容
        String key = ticketKey(auth, "confirm", ticket);
        String value = read(key);

        // 2. 删除票据键，仅当本次调用实际删除成功时放行，防止并发重复消费
        if (!Boolean.TRUE.equals(redis.delete(key))) {
            throw invalid();
        }
        return value;
    }

    /**
     * 读取退订邮件票据内容
     * 退订票据支持幂等重复点击，因此读取后不立即删除。
     *
     * @param ticket 原始退订票据字符串
     * @return Redis 中存储的退订票据 JSON 内容
     */
    String readUnsubscribe(String ticket) {
        return read(ticketKey(auth, "unsubscribe", ticket));
    }

    /**
     * 按 Redis 键读取票据原始值
     * 键不存在或已过期时统一抛出无效票据异常。
     *
     * @param key Redis 完整键名
     * @return 票据对应的 JSON 字符串
     */
    private String read(String key) {
        String value = redis.opsForValue().get(key);
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    /**
     * 校验票据格式并构造对应的 Redis 存储键
     * 票据经摘要后再拼接键名，避免明文票据直接落入 Redis 键空间。
     *
     * @param auth 认证配置属性（提供 Redis 前缀）
     * @param kind 票据类型（confirm 或 unsubscribe）
     * @param ticket 原始 43 位 URL 安全票据字符串
     * @return 完整的 Redis 键名
     */
    static String ticketKey(AuthProperties auth, String kind, String ticket) {
        if (ticket == null || !ticket.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }
        return auth.getRedisPrefix() + "subscription:" + kind + ":" + TokenUtils.digest(ticket);
    }

    /**
     * 构造统一的订阅票据无效异常
     *
     * @return 400 业务异常
     */
    private static BusinessException invalid() {
        return new BusinessException(400, "SUBSCRIPTION_TICKET_INVALID", MessageConstant.SUBSCRIPTION_TICKET_INVALID);
    }
}
