package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.annotation.UserProfileCacheEvict;
import com.xuan.config.OAuthConfiguration;
import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.constant.ValidationMessages;
import com.xuan.dto.AdminUserCreateDTO;
import com.xuan.dto.AdminUserQueryDTO;
import com.xuan.dto.AdminUserUpdateDTO;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.PasswordClearDTO;
import com.xuan.dto.PasswordSetDTO;
import com.xuan.dto.ProfilePatchDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.dto.UserRolesDTO;
import com.xuan.entity.SysRole;
import com.xuan.entity.SysUser;
import com.xuan.entity.SysUserOAuth;
import com.xuan.enumeration.EmailCodePurpose;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.OAuthBindingMapper;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ICaptchaService;
import com.xuan.service.IUserService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.IpLocationResolver;
import com.xuan.utils.IpUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.SessionUtils.LoginSession;
import com.xuan.utils.SessionUtils.MobileDevice;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.MeVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.OAuthBindingVO;
import com.xuan.vo.SessionVO;
import com.xuan.vo.UserAdminVO;
import com.xuan.vo.UserRoleVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 用户服务实现类
 * 管理账号、角色与多端会话，关键安全变更同步撤销会话，授权调整时保护最后一名有效管理员。
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements IUserService {

    /**
     * 用户数据访问层
     */
    private final UserMapper userMapper;

    /**
     * 邮件订阅数据访问层（换绑邮箱时停用旧邮箱订阅）
     */
    private final SubscriptionMapper subscriptionMapper;

    /**
     * 第三方 OAuth 绑定数据访问层
     */
    private final OAuthBindingMapper oauthBindingMapper;

    /**
     * 授权关系数据访问层
     */
    private final AuthorizationMapper authorizationMapper;

    /**
     * 权限与菜单能力提供器
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 授权缓存管理服务
     */
    private final AuthorizationService authorizationService;

    /**
     * BCrypt 密码加密与校验组件
     */
    private final BCryptPasswordEncoder bcryptPasswordEncoder;

    /**
     * 会话管理工具类
     */
    private final SessionUtils sessionUtils;

    /**
     * 第三方 OAuth 平台启用配置
     */
    private final OAuthConfiguration oauthConfiguration;

    /**
     * 系统时钟（用于生成登录认证时间戳）
     */
    private final Clock clock;

    /**
     * 图形与邮箱验证码服务
     */
    private final ICaptchaService captchaService;

    /**
     * 邮箱验证码发送限流配置
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 认证与可信代理配置属性
     */
    private final AuthProperties authProperties;

    /**
     * 登录 IP 归属地解析组件
     */
    private final IpLocationResolver ipLocationResolver;

    /**
     * 文件引用解析与同步工具类
     */
    private final FileUrlUtils fileUrls;

    /**
     * 后台访问守卫工厂
     * AdminGuard 需通过本服务核对账号实时状态，延迟获取以避免构造器循环依赖。
     */
    private final ObjectFactory<AdminGuard> adminGuard;

    /**
     * 分页查询后台用户列表
     * 在同一只读事务中读取用户分页和全部关联角色，仅返回允许展示的脱敏视图，不直接暴露数据库实体。
     *
     * @param query 分页与多条件筛选参数
     * @param roleId 可选的角色 ID 筛选条件
     * @return 后台用户分页视图结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<UserAdminVO> adminList(AdminUserQueryDTO query, Long roleId) {
        // 1. 核验后台用户查询权限并执行用户分页查询
        adminGuard.getObject().requireScope("sys:user:query");
        Page<SysUser> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysUser> page = userMapper.adminPage(pagination, query, roleId);

        // 2. 当前页为空时直接返回空分页，无需继续查询角色关联
        if (page.getRecords().isEmpty()) {
            IPage<UserAdminVO> emptyPage = page.convert(user -> adminView(user, List.of()));
            return PageResult.from(emptyPage);
        }

        // 3. 批量加载本页全部用户的已分配角色并按用户 ID 分组，避免 N+1 查询
        List<Long> userIds = page.getRecords().stream().map(SysUser::getUserId).toList();
        Map<Long, List<UserRoleVO>> rolesByUser = new HashMap<>();
        for (UserMapper.UserRoleRow row : userMapper.assignedRolesByUsers(userIds)) {
            rolesByUser.computeIfAbsent(row.getUserId(), id -> new ArrayList<>()).add(row);
        }

        // 4. 按用户组装脱敏视图对象，无角色时默认空列表
        IPage<UserAdminVO> views = page.convert(user -> {
            List<UserRoleVO> roles = rolesByUser.getOrDefault(user.getUserId(), List.of());
            return adminView(user, roles);
        });
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询后台用户详情
     * 在同一只读事务中读取用户资料与全部关联角色。
     *
     * @param userId 目标用户 ID
     * @return 后台用户详情视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public UserAdminVO adminDetail(long userId) {
        adminGuard.getObject().requireScope("sys:user:query");
        return adminView(requireUser(userMapper.selectById(userId)));
    }

    /**
     * 查询目标账号当前仍有效的移动端登录会话列表
     *
     * @param userId 目标用户 ID
     * @return 活跃移动端设备会话列表
     */
    @Override
    public List<MobileDevice> adminMobileDevices(long userId) {
        adminGuard.getObject().requireScope("sys:user:update");
        requireUser(userMapper.selectById(userId));
        return sessionUtils.mobileDevices(userId);
    }

    /**
     * 后台强制撤销目标用户的登录会话
     * 核验更新权限及目标用户存在性后，未指定会话 ID 时撤销全部会话，指定时仅踢出对应移动设备。
     *
     * @param userId 目标用户 ID
     * @param sessionId 指定要撤销的移动端会话 ID，传 null 表示撤销全部会话
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.REVOKE_SESSIONS, target = "sys:user", permission = "sys:user:update", targetIdArgument = 0)
    public void adminRevokeSessions(long userId, String sessionId) {
        // 1. 校验更新权限并确认目标用户存在
        requireAdminTarget(userId, "sys:user:update");

        // 2. 按是否指定会话 ID 撤销全部会话或单台移动设备会话
        if (sessionId == null) {
            sessionUtils.revokeAll(userId);
            return;
        }
        sessionUtils.revokeMobileDevice(userId, sessionId);
    }

    /**
     * 后台创建本站密码账号
     * 仅写入基础资料与加密密码，初始不分配任何角色，也不签发登录会话。
     *
     * @param request 后台创建用户参数
     * @return 创建并回查审计时间后的后台用户详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:user", permission = "sys:user:create")
    public UserAdminVO adminCreate(AdminUserCreateDTO request) {
        // 1. 校验密码规则、后台创建权限及头像地址合法性
        checkPassword("password", request.getPassword());
        adminGuard.getObject().requireScope("sys:user:create");
        UrlUtils.requireValid(request.getAvatar());

        // 2. 组装允许创建的账号字段并写入数据库（角色通过独立接口分配）
        SysUser user = SysUser.builder()
                .username(request.getUsername())
                .passwordHash(bcryptPasswordEncoder.encode(request.getPassword()))
                .nickname(request.getNickname())
                .email(request.getEmail())
                .avatar(request.getAvatar())
                .intro(request.getIntro())
                .status(request.getStatus())
                .build();
        insertUser(user);

        // 3. 回查数据库生成的审计时间并返回视图
        SysUser created = userMapper.selectById(user.getUserId());
        return adminView(created);
    }

    /**
     * 后台更新用户基础资料
     * 保留用户名、密码、启停状态及既有角色关联；换绑邮箱时须验证新邮箱验证码，并同步停用旧邮箱订阅。
     *
     * @param userId 目标用户 ID
     * @param request 后台资料更新参数
     * @return 更新并回查后的后台用户详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:user", permission = "sys:user:update", targetIdArgument = 0)
    @UserProfileCacheEvict
    public UserAdminVO adminUpdate(long userId, AdminUserUpdateDTO request) {
        // 1. 校验更新权限、目标用户存在性、头像格式及新邮箱验证码
        SysUser user = requireAdminTarget(userId, "sys:user:update");
        UrlUtils.requireValid(request.getAvatar());
        updateVerifiedEmail(user, request.getEmail(), request.getEmailCode());

        // 2. 仅替换允许编辑的资料字段，保留状态、密码与角色关联
        user.setNickname(request.getNickname());
        user.setAvatar(request.getAvatar());
        user.setIntro(request.getIntro());
        try {
            userMapper.updateAdmin(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }

        // 3. 同步头像文件引用，停用与当前邮箱不一致的旧订阅，并回查最新资料
        fileUrls.images("USER", user.getUserId(), user.getAvatar());
        retireSubscriptionForEmailChange(user);
        SysUser updated = userMapper.selectById(userId);
        return adminView(updated);
    }

    /**
     * 后台向目标用户待换绑的新邮箱发送验证码
     * 先核验更新权限与目标存在性，再执行频率限制并发送与操作者及目标绑定的换绑验证码。
     *
     * @param userId 目标用户 ID
     * @param email 待绑定的新邮箱地址
     * @param request 当前 HTTP 请求（用于限流识别）
     */
    @Override
    public void sendAdminEmailChangeCode(long userId, String email, HttpServletRequest request) {
        adminGuard.getObject().requireScope("sys:user:update");
        requireUser(userMapper.selectById(userId));
        rateLimits.email(request, email);
        captchaService.sendEmail(email, emailChangePurpose(userId));
    }

    /**
     * 替换目标用户的全部角色授权
     * 获取管理员保护锁后校验全部待分配角色均存在且启用；仅当角色集合发生变化时写库并撤销会话。
     *
     * @param userId 目标用户 ID
     * @param request 目标角色 ID 列表（空列表表示清空角色）
     * @return 更新并回查后的后台用户详情视图
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.MESSAGES}, allEntries = true)
    @OperationLog(type = OperationLogType.GRANT, target = "sys:user", permission = "sys:user:assignRole", targetIdArgument = 0)
    public UserAdminVO adminAssignRoles(long userId, UserRolesDTO request) {
        // 1. 获取管理员保护锁，校验角色分配权限与目标用户存在性
        lockAdminGuard();
        SysUser user = requireAdminTarget(userId, "sys:user:assignRole");

        // 2. 排序目标角色并校验所有待分配角色均存在且处于启用状态
        List<Long> next = request.getRoleIds().stream().sorted().toList();
        requireEnabledRoles(next);

        // 3. 仅在角色集合发生变化时替换关联、校验最后管理员并撤销会话
        List<Long> previous = authorizationMapper.roleIds(userId);
        if (!previous.equals(next)) {
            replaceRoles(user, previous, next);
        }

        // 4. 回查最新用户资料及角色集合并返回视图
        SysUser updated = userMapper.selectById(userId);
        return adminView(updated);
    }

    /**
     * 批量启用或禁用用户账号
     * 校验整批目标完成后仅更新状态变化项；禁用场景须保留最后有效管理员，并在提交前撤销被禁用账号会话。
     *
     * @param items 选中的用户 ID 字符串列表
     * @param status 目标启停状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:user", permission = "sys:user:update")
    @UserProfileCacheEvict
    public void adminSetStatusBatch(List<String> items, int status) {
        // 1. 获取管理员保护锁、校验更新权限并加载全部目标用户
        Map<Long, SysUser> targets = requireAdminTargets(items, "sys:user:update");

        // 2. 筛选状态实际发生变化的账号并批量写入新状态
        List<Long> changed = new ArrayList<>();
        for (SysUser user : targets.values()) {
            if (user.getStatus() != status) {
                changed.add(user.getUserId());
            }
        }
        if (!changed.isEmpty()) {
            userMapper.updateStatus(changed, status);
        }

        // 3. 若本次操作为禁用，按整批结果检查是否仍保留有效管理员
        if (status == StatusConstant.DISABLED) {
            requireRemainingAdmin();
        }

        // 4. 禁用时在事务提交前撤销本次被禁用账号的会话，提交后清理目标用户授权缓存
        // 注意：主动撤销本人会话后不再复核当前 Token，否则合法的自我禁用会必然回滚
        if (status == StatusConstant.DISABLED) {
            changed.forEach(sessionUtils::revokeAll);
        }
        authorizationService.evictAfterCommit(targets.keySet());
    }

    /**
     * 批量删除用户账号
     * 存在内容引用的账号禁止删除；清理全部账号附属关联并解除历史记录引用后删除用户，同时保护最后有效管理员。
     *
     * @param items 选中的用户 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:user", permission = "sys:user:delete")
    @CacheEvict(cacheNames = CacheConstant.STATISTICS, allEntries = true)
    public void adminDeleteBatch(List<String> items) {
        // 1. 获取管理员保护锁、校验删除权限并加载全部目标用户
        Map<Long, SysUser> targets = requireAdminTargets(items, "sys:user:delete");
        List<Long> ids = List.copyOf(targets.keySet());

        // 2. 检查是否存在文章、评论等业务内容引用，存在引用时拒绝删除
        if (userMapper.hasContentReferences(ids)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.USER_IN_USE);
        }

        // 3. 清理账号附属关联，解除历史记录中的用户引用，再删除账号及头像引用
        userMapper.deleteRoles(ids);
        userMapper.deleteOAuthBindings(ids);
        userMapper.deleteArticleLikes(ids);
        userMapper.deleteLinkQuota(ids);
        userMapper.deleteSubscription(ids);
        userMapper.clearLinkApplicant(ids);
        userMapper.clearPageViewUser(ids);
        userMapper.clearAuditUser(ids);
        userMapper.deleteByIds(ids);
        fileUrls.clearBatch("USER", ids);

        // 4. 确认仍有有效管理员，撤销被删用户全部会话并安排提交后清理授权缓存
        requireRemainingAdmin();
        for (long userId : targets.keySet()) {
            sessionUtils.revokeAll(userId);
        }
        authorizationService.evictAfterCommit(targets.keySet());
    }

    /**
     * 前台用户注册
     * 校验注册用途邮箱验证码后创建启用账号并分配默认 member 角色，仅返回资料不自动登录。
     *
     * @param request 注册提交参数
     * @return 注册成功后的本人资料视图
     */
    @Override
    @Transactional
    public MeVO register(RegisterDTO request) {
        // 1. 校验密码规则并核销注册用途邮箱验证码
        checkPassword("password", request.getPassword());
        captchaService.verifyEmail(request.getEmail(), ICaptchaService.REGISTER, request.getEmailCode());

        // 2. 组装允许注册的字段，密码使用随机盐 BCrypt 加密，账号状态由服务端固定为启用
        SysUser user = SysUser.builder()
                .username(request.getUsername())
                .nickname(request.getNickname())
                .email(request.getEmail())
                .passwordHash(bcryptPasswordEncoder.encode(request.getPassword()))
                .status(StatusConstant.ENABLED)
                .build();

        // 3. 在同一事务内写入用户并分配启用的 member 角色，角色缺失则回滚注册
        createMember(user);

        // 4. 回查数据库生成的时间并返回本人资料，不自动签发会话
        SysUser created = userMapper.selectById(user.getUserId());
        return view(created);
    }

    /**
     * 使用用户名和密码登录
     * 校验密码和账号启用状态，后台及移动端额外核验后台入口权限，并在同一事务内更新登录信息与签发会话。
     *
     * @param request 登录凭据参数
     * @param timeoutSeconds 会话有效期（秒）
     * @param mobile 是否为移动端登录
     * @return 新签发的登录会话及响应载荷
     */
    @Override
    @Transactional
    public LoginSession login(LoginDTO request, int timeoutSeconds, boolean mobile) {
        // 1. 校验密码格式并核对数据库中的用户名与 BCrypt 密码哈希
        checkPassword("password", request.getPassword());
        SysUser user = userMapper.loginCredentials(request.getUsername());
        if (user == null || user.getPasswordHash() == null
                || !bcryptPasswordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.INVALID_CREDENTIALS);
        }

        // 2. 校验账号启用状态；后台或移动端登录须具备后台访问权限
        enabled(user);
        String method = AuthConstant.LOGIN_PASSWORD;
        if (mobile || timeoutSeconds == SessionUtils.ADMIN_TIMEOUT_SECONDS) {
            authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
            method = mobile ? SessionUtils.MOBILE_PASSWORD : AuthConstant.LOGIN_ADMIN_PASSWORD;
        }

        // 3. 记录最近登录信息并签发对应登录端的会话
        return createSession(user, clock.millis(), method, timeoutSeconds);
    }

    /**
     * 发送注册或前台登录邮箱验证码
     * 发送操作不创建账号，且验证码按请求用途严格隔离。
     *
     * @param request 邮箱地址与验证码用途参数
     */
    @Override
    public void sendEmailCode(EmailCodeDTO request) {
        // 1. 注册用途直接发送注册验证码
        if (request.getPurpose() == EmailCodePurpose.REGISTER) {
            captchaService.sendEmail(request.getEmail(), ICaptchaService.REGISTER);
            return;
        }

        // 2. 登录用途先确认邮箱已在系统注册，再发送登录验证码
        boolean registered = userMapper.exists(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getEmail, request.getEmail()));
        if (!registered) {
            throw unregisteredEmail();
        }
        captchaService.sendEmail(request.getEmail(), ICaptchaService.LOGIN);
    }

    /**
     * 发送后台登录邮箱验证码
     * 校验账号已注册、已启用且具备后台入口权限后发送验证码，邮件发送失败直接抛出异常。
     *
     * @param request 邮箱地址参数
     */
    @Override
    @Transactional
    public void sendAdminEmailCode(EmailAddressDTO request) {
        // 1. 查询账号并核对注册状态与启用状态
        SysUser user = userMapper.byEmail(request.getEmail());
        if (user == null) {
            throw unregisteredEmail();
        }
        enabled(user);

        // 2. 校验后台入口权限后发送后台登录专用验证码
        authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
        captchaService.sendEmail(user.getEmail(), ICaptchaService.ADMIN_LOGIN);
    }

    /**
     * 使用邮箱验证码登录
     * 按前后台登录端隔离验证码用途，后台与移动端须具备后台入口权限，验证通过后签发会话。
     *
     * @param request 邮箱及验证码登录参数
     * @param timeoutSeconds 会话有效期（秒）
     * @param mobile 是否为移动端登录
     * @return 新签发的登录会话及响应载荷
     */
    @Override
    @Transactional
    public LoginSession loginEmail(EmailLoginDTO request, int timeoutSeconds, boolean mobile) {
        // 1. 根据登录端确定验证码用途并查找邮箱对应账号；未注册时丢弃旧验证码并报错
        SysUser user = userMapper.byEmail(request.getEmail());
        boolean admin = mobile || timeoutSeconds == SessionUtils.ADMIN_TIMEOUT_SECONDS;
        String purpose = admin ? ICaptchaService.ADMIN_LOGIN : ICaptchaService.LOGIN;
        if (user == null) {
            captchaService.discardEmail(request.getEmail(), purpose);
            throw unregisteredEmail();
        }

        // 2. 核销邮箱验证码并校验账号启用状态；后台及移动端额外核验后台入口权限
        captchaService.verifyEmail(request.getEmail(), purpose, request.getEmailCode());
        enabled(user);
        String method = AuthConstant.LOGIN_EMAIL;
        if (admin) {
            authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
            method = mobile ? SessionUtils.MOBILE_EMAIL : AuthConstant.LOGIN_ADMIN_EMAIL;
        }

        // 3. 更新最近登录记录并按登录端签发会话
        return createSession(user, clock.millis(), method, timeoutSeconds);
    }

    /**
     * 获取当前登录用户 ID 并实时校验账号状态
     * 身份取自本站活跃会话，账号启用状态实时查库核对，不依赖登录时缓存的旧状态。
     *
     * @return 当前确认存在且已启用的用户 ID
     */
    @Override
    public long requireCurrent() {
        long userId = sessionUtils.currentUserId();
        enabled(userMapper.selectById(userId));
        return userId;
    }

    /**
     * 移动端主动退出登录
     * 复核当前账号状态、会话有效性与后台入口权限后，仅注销当前本次移动会话。
     */
    @Override
    @Transactional
    public void logoutMobile() {
        SysUser user = loadCurrent();
        authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
        sessionUtils.logout();
    }

    /**
     * 查询当前登录用户的个人资料
     * 在只读事务快照内校验账号启用状态与会话有效性，返回脱敏后的本人视图。
     *
     * @return 当前登录用户的个人资料视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MeVO me() {
        // 1. 获取当前会话用户并实时校验启用状态与令牌活跃性
        long userId = sessionUtils.currentUserId();
        SysUser user = userMapper.selectById(userId);
        enabled(user);
        sessionUtils.requireActive(sessionUtils.currentToken(), userId);

        // 2. 组装脱敏后的个人资料视图返回
        return view(user);
    }

    /**
     * 向当前用户拟换绑的新邮箱发送验证码
     * 校验当前登录状态并对请求执行发送限流。
     *
     * @param email 待绑定的新邮箱地址
     * @param request 当前 HTTP 请求（用于限流识别）
     */
    @Override
    public void sendEmailChangeCode(String email, HttpServletRequest request) {
        long userId = requireCurrent();
        rateLimits.email(request, email);
        captchaService.sendEmail(email, emailChangePurpose(userId));
    }

    /**
     * 按需更新当前用户的个人资料
     * 仅修改客户端显式传入的字段；换绑邮箱时核销新邮箱验证码并停用旧邮箱订阅，同时同步头像引用。
     *
     * @param request 个人资料局部更新参数
     * @return 更新并回查后的本人资料视图
     */
    @Override
    @Transactional
    @UserProfileCacheEvict
    public MeVO patch(ProfilePatchDTO request) {
        // 1. 校验当前登录账号状态与活跃会话
        SysUser user = loadCurrent();

        // 2. 仅应用客户端显式提交的字段，头像和简介允许置空，换绑邮箱须先核验验证码
        if (request.hasNickname()) {
            user.setNickname(request.getNickname());
        }
        if (request.hasAvatar()) {
            UrlUtils.requireValid(request.getAvatar());
            user.setAvatar(request.getAvatar());
        }
        if (request.hasIntro()) {
            user.setIntro(request.getIntro());
        }
        if (request.hasEmail()) {
            updateVerifiedEmail(user, request.getEmail(), request.getEmailCode());
        }

        // 3. 写入资料更新，唯一键冲突时映射为对应字段错误提示
        try {
            userMapper.updateProfile(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }

        // 4. 同步头像文件引用，换绑邮箱时停用旧订阅，并回查最新资料
        fileUrls.images("USER", user.getUserId(), user.getAvatar());
        if (request.hasEmail()) {
            retireSubscriptionForEmailChange(user);
        }
        SysUser updated = userMapper.selectById(user.getUserId());
        return view(updated);
    }

    /**
     * 设置或修改当前用户的登录密码
     * 要求近期认证会话，已有密码时必须校验原密码；写入新哈希后撤销全部会话，Redis 失败则整笔回滚。
     *
     * @param request 密码设置/修改参数
     */
    @Override
    @Transactional
    public void setPassword(PasswordSetDTO request) {
        // 1. 校验新旧密码格式、当前账号状态以及近期认证要求
        checkPassword("currentPassword", request.getCurrentPassword());
        checkPassword("newPassword", request.getNewPassword());
        SysUser user = loadCurrent();
        sessionUtils.requireRecent(sessionUtils.currentToken(), user.getUserId(), user.getPasswordHash() == null);

        // 2. 区分首次设密与修改密码：无原密码时禁止传入旧密码，已有密码时必须校验原密码
        if (user.getPasswordHash() == null) {
            if (request.hasCurrentPassword()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CURRENT_PASSWORD_UNEXPECTED);
            }
        } else {
            verifyPassword(user, request.getCurrentPassword());
        }

        // 3. 保存新密码哈希并撤销全部登录会话，撤销失败则回滚数据库修改
        userMapper.updatePassword(user.getUserId(), bcryptPasswordEncoder.encode(request.getNewPassword()));
        sessionUtils.revokeAll(user.getUserId());
    }

    /**
     * 清除当前用户的密码登录方式
     * 要求近期认证并核验当前密码，且账号必须至少保留一种已启用的第三方 OAuth 绑定，清除后撤销全部会话。
     *
     * @param request 清除密码所需的当前密码校验参数
     */
    @Override
    @Transactional
    public void clearPassword(PasswordClearDTO request) {
        // 1. 校验当前密码格式、登录状态、近期认证以及当前是否已设置密码
        checkPassword("currentPassword", request.getCurrentPassword());
        SysUser user = loadCurrent();
        sessionUtils.requireRecent(sessionUtils.currentToken(), user.getUserId(), false);
        if (user.getPasswordHash() == null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.PASSWORD_NOT_SET);
        }
        verifyPassword(user, request.getCurrentPassword());

        // 2. 校验至少保留一种当前系统启用中的第三方平台绑定，防止清除最后一种登录方式
        if (!hasAvailableBinding(user.getUserId(), null)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "LAST_LOGIN_METHOD", MessageConstant.LOGIN_METHOD_REQUIRED);
        }

        // 3. 将密码哈希置空并在事务提交前撤销全部本站会话
        userMapper.updatePassword(user.getUserId(), null);
        sessionUtils.revokeAll(user.getUserId());
    }

    /**
     * 查询当前用户已绑定的可用第三方平台列表
     * 仅返回系统当前已启用的平台名称与绑定时间，不泄露第三方原始身份标识（uuid）。
     *
     * @return 可用第三方平台绑定视图列表
     */
    @Override
    public List<OAuthBindingVO> bindings() {
        long userId = requireCurrent();
        List<SysUserOAuth> bindings = oauthBindingMapper.findByUser(userId);
        return bindings.stream()
                .filter(binding -> oauthConfiguration.enabledSources().contains(binding.getSource()))
                .map(binding -> OAuthBindingVO.builder()
                        .source(binding.getSource())
                        .createTime(binding.getCreateTime())
                        .build()).toList();
    }

    /**
     * 解除当前用户指定第三方平台的绑定关系
     * 要求近期认证并确保解绑后仍至少保留密码或其他可用平台登录方式，解绑后撤销全部会话。
     *
     * @param source 第三方平台标识
     */
    @Override
    @Transactional
    public void unbind(String source) {
        // 1. 校验平台启用状态、当前账号活跃性以及近期认证要求
        oauthConfiguration.requireEnabled(source);
        SysUser user = loadCurrent();
        sessionUtils.requireRecent(sessionUtils.currentToken(), user.getUserId(), false);

        // 2. 确认目标绑定存在，且解绑后不会导致账号失去所有可用登录方式
        List<SysUserOAuth> bindings = oauthBindingMapper.findByUser(user.getUserId());
        if (bindings.stream().noneMatch(binding -> source.equals(binding.getSource()))) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.OAUTH_BINDING_NOT_FOUND);
        }
        if (user.getPasswordHash() == null && !hasAvailableBinding(user.getUserId(), source)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "LAST_LOGIN_METHOD", MessageConstant.LOGIN_METHOD_REQUIRED);
        }

        // 3. 按用户与平台双条件删除绑定并撤销全部会话，Redis 失败则回滚删除
        oauthBindingMapper.deleteBinding(user.getUserId(), source);
        sessionUtils.revokeAll(user.getUserId());
    }

    /**
     * 根据已验证的第三方平台身份解析对应的启用账号
     * 未绑定时要求先完成邮箱注册并手动绑定，不允许绕过注册校验自动建号。
     *
     * @param source 第三方平台标识
     * @param uuid 第三方平台已验证的用户唯一标识
     * @return 绑定的启用用户 ID
     */
    @Override
    @Transactional
    public long resolveOAuth(String source, String uuid) {
        // 1. 仅按平台和已验证的身份标识查找绑定关系，未绑定则拒绝登录
        SysUserOAuth existing = oauthBindingMapper.findIdentity(source, uuid);
        if (existing == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), "OAUTH_NOT_BOUND", MessageConstant.OAUTH_REGISTRATION_REQUIRED);
        }

        // 2. 核对目标用户处于启用状态，并复核绑定关系未被并发变更
        SysUser user = userMapper.selectById(existing.getUserId());
        enabled(user);
        SysUserOAuth current = oauthBindingMapper.findIdentity(source, uuid);
        if (current == null || !current.getUserId().equals(user.getUserId())) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.OAUTH_BINDING_CHANGED);
        }
        return user.getUserId();
    }

    /**
     * 为当前用户绑定已验证的第三方平台身份
     * 复核发起绑定时的原会话令牌；同一身份重复绑定幂等返回，同平台不同身份或被他人占用时拒绝覆盖。
     *
     * @param userId 目标用户 ID
     * @param tokenHash 发起绑定流程时的原会话令牌摘要
     * @param source 第三方平台标识
     * @param uuid 第三方平台用户唯一标识
     * @return 脱敏后的第三方绑定视图（不包含 uuid）
     */
    @Override
    @Transactional
    public OAuthBindingVO bindOAuth(long userId, String tokenHash, String source, String uuid) {
        // 1. 校验用户启用状态并复核发起绑定时的原会话仍然有效
        enabled(userMapper.selectById(userId));
        sessionUtils.originalToken(userId, tokenHash);

        // 2. 检查同平台已有绑定：同一身份幂等返回，不同身份拒绝覆盖
        List<SysUserOAuth> bindings = oauthBindingMapper.findByUser(userId);
        for (SysUserOAuth binding : bindings) {
            if (!source.equals(binding.getSource())) {
                continue;
            }
            if (uuid.equals(binding.getUuid())) {
                return OAuthBindingVO.builder()
                        .source(source)
                        .createTime(binding.getCreateTime())
                        .build();
            }
            throw new BusinessException(HttpStatus.CONFLICT.value(), "OAUTH_BIND_CONFLICT", MessageConstant.OAUTH_IDENTITY_ALREADY_BOUND);
        }

        // 3. 写入绑定记录，依靠数据库唯一键阻止同一第三方身份被跨账号重复绑定
        try {
            insertBinding(userId, source, uuid);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "OAUTH_BIND_CONFLICT", MessageConstant.OAUTH_IDENTITY_ALREADY_BOUND);
        }

        // 4. 回查数据库生成的绑定时间，仅返回脱敏视图
        SysUserOAuth saved = oauthBindingMapper.findByUser(userId).stream()
                .filter(binding -> source.equals(binding.getSource()))
                .findFirst()
                .orElseThrow();
        return OAuthBindingVO.builder()
                .source(source)
                .createTime(saved.getCreateTime())
                .build();
    }

    /**
     * 使用已验证的第三方平台身份签发登录会话
     * 复核账号状态与绑定归属，认证时间严格沿用第三方验证完成时刻，防止票据兑换延迟导致续期。
     *
     * @param userId 已解析的本站用户 ID
     * @param source 第三方平台标识
     * @param uuid 第三方平台用户唯一标识
     * @param authenticatedAt 第三方身份验证完成时间戳（毫秒）
     * @param timeoutSeconds 会话有效期（秒）
     * @return 新签发的登录会话及响应载荷
     */
    @Override
    @Transactional
    public LoginSession loginOAuth(long userId, String source, String uuid, long authenticatedAt, int timeoutSeconds) {
        // 1. 校验用户启用状态
        SysUser user = userMapper.selectById(userId);
        enabled(user);

        // 2. 复核该第三方身份当前仍归属此用户，防止旧票据恢复已解绑的身份
        SysUserOAuth binding = oauthBindingMapper.findIdentity(source, uuid);
        if (binding == null || !binding.getUserId().equals(userId)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), "OAUTH_STATE_INVALID", MessageConstant.OAUTH_IDENTITY_UNBOUND);
        }

        // 3. 后台登录额外校验入口权限，并沿用第三方验证时刻签发会话
        boolean admin = timeoutSeconds == SessionUtils.ADMIN_TIMEOUT_SECONDS;
        if (admin) {
            authorizationProvider.requireScope(userId, AuthConstant.PERM_ADMIN_ACCESS);
        }
        String method = admin ? AuthConstant.LOGIN_ADMIN_OAUTH : AuthConstant.LOGIN_OAUTH;
        return createSession(user, authenticatedAt, method, timeoutSeconds);
    }

    /**
     * 查询当前启用用户的角色、权限及数据范围能力快照
     *
     * @return 当前用户的授权能力视图
     */
    @Override
    public CapabilitiesVO currentCapabilities() {
        return authorizationProvider.capabilities(requireCurrent());
    }

    /**
     * 查询当前启用用户可访问的后台菜单树
     *
     * @return 菜单树根节点列表
     */
    @Override
    public List<MenuNodeVO> currentMenus() {
        return authorizationProvider.menus(requireCurrent());
    }

    /**
     * 获取固定管理员角色的行级保护锁
     * 用于串行化可能影响管理员资格的并发写入，防止多个请求同时通过最后有效管理员校验。
     */
    private void lockAdminGuard() {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ADMIN_ROLE_NOT_INITIALIZED);
        }
    }

    /**
     * 校验目标用户记录是否存在
     * 须在后台鉴权通过后调用，避免未授权探测账号是否存在。
     *
     * @param user 数据库查询得到的用户实体
     * @return 已确认存在的用户实体，不存在时抛出 404 业务异常
     */
    private SysUser requireUser(SysUser user) {
        if (user == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.USER_NOT_FOUND);
        }
        return user;
    }

    /**
     * 校验待分配角色是否全部存在且处于启用状态
     * 空集合表示清空用户角色，直接放行无需查询。
     *
     * @param roleIds 去重排序后的待分配角色 ID 列表
     */
    private void requireEnabledRoles(List<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return;
        }
        List<SysRole> roles = userMapper.loadRoles(roleIds);
        if (roles.size() != roleIds.size() || roles.stream().anyMatch(role -> role.getStatus() != StatusConstant.ENABLED)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ROLE_IDS);
        }
    }

    /**
     * 替换用户的角色关联并执行安全收尾
     * 若从启用账号上移除了管理员角色，则检查最后有效管理员；随后撤销全部会话并在提交后清理授权缓存。
     *
     * @param user 目标用户实体
     * @param previous 变更前的角色 ID 列表
     * @param next 变更后的角色 ID 列表
     */
    private void replaceRoles(SysUser user, List<Long> previous, List<Long> next) {
        // 1. 删除原有角色关联并写入新的角色集合
        long userId = user.getUserId();
        userMapper.deleteRoles(List.of(userId));
        if (!next.isEmpty()) {
            userMapper.insertRoles(userId, next);
        }

        // 2. 从启用账号移除管理员角色时，确认系统仍存在其他有效管理员
        if (user.getStatus() == StatusConstant.ENABLED
                && previous.contains(AuthConstant.ROLE_ADMIN_ID)
                && !next.contains(AuthConstant.ROLE_ADMIN_ID)) {
            requireRemainingAdmin();
        }

        // 3. 撤销该用户全部登录会话，并安排事务提交后清理授权缓存（撤销失败将回滚变更）
        sessionUtils.revokeAll(userId);
        authorizationService.evictAfterCommit(userId);
    }

    /**
     * 获取管理员保护锁、校验操作权限并批量加载目标用户
     * 若任意目标 ID 不存在则抛出 404 业务异常。
     *
     * @param items 选中的用户 ID 字符串列表
     * @param permission 当前操作所需权限编码
     * @return 按目标顺序维护的用户 ID 到实体映射表
     */
    private Map<Long, SysUser> requireAdminTargets(List<String> items, String permission) {
        // 1. 先加管理员保护锁并核验当前操作者的后台权限
        lockAdminGuard();
        adminGuard.getObject().requireScope(permission);

        // 2. 解析目标 ID 并批量查询，核对全部目标均存在
        List<Long> ids = BatchUtils.ids(items);
        Map<Long, SysUser> targets = new LinkedHashMap<>();
        for (SysUser user : userMapper.selectByIds(ids)) {
            targets.put(user.getUserId(), user);
        }
        if (targets.size() != ids.size()) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.USER_NOT_FOUND);
        }
        return targets;
    }

    /**
     * 校验后台操作权限并加载单个目标用户
     *
     * @param userId 目标用户 ID
     * @param permission 当前操作所需权限编码
     * @return 已确认存在的用户实体
     */
    private SysUser requireAdminTarget(long userId, String permission) {
        adminGuard.getObject().requireScope(permission);
        return requireUser(userMapper.selectById(userId));
    }

    /**
     * 检查变更后系统剩余的有效管理员人数
     * 调用方必须已提前获取固定管理员角色保护锁，失去最后一人时抛出冲突异常并回滚。
     */
    private void requireRemainingAdmin() {
        if (userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.LAST_ADMIN, MessageConstant.LAST_ADMIN_REQUIRED);
        }
    }

    /**
     * 组装后台单个用户的详情视图
     * 自动加载该用户全部已分配角色（包含禁用角色），不暴露密码哈希。
     *
     * @param user 已确认存在的用户实体
     * @return 后台用户视图对象
     */
    private UserAdminVO adminView(SysUser user) {
        List<UserRoleVO> roles = userMapper.assignedRoles(user.getUserId());
        return adminView(user, roles);
    }

    /**
     * 使用预加载的角色列表组装后台用户视图
     * 供分页列表复用，避免按行逐个查询角色关联。
     *
     * @param user 用户实体
     * @param roles 该用户已分配的角色视图列表
     * @return 后台用户视图对象
     */
    private UserAdminVO adminView(SysUser user, List<UserRoleVO> roles) {
        List<Long> roleIds = roles.stream().map(UserRoleVO::getRoleId).toList();
        return UserAdminVO.builder()
                .userId(user.getUserId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .avatar(user.getAvatar())
                .intro(user.getIntro())
                .status(user.getStatus())
                .hasPassword(user.getPasswordHash() != null)
                .lastLoginTime(user.getLastLoginTime())
                .createTime(user.getCreateTime())
                .updateTime(user.getUpdateTime())
                .roleIds(roleIds)
                .lastLoginIp(user.getLastLoginIp())
                .lastLoginLocation(user.getLastLoginLocation())
                .roles(roles)
                .build();
    }

    /**
     * 构造邮箱未注册的认证失败异常
     * 返回 401 状态码以保持与普通登录失败一致的计数策略。
     *
     * @return 401 业务异常
     */
    private BusinessException unregisteredEmail() {
        return new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.EMAIL_NOT_REGISTERED);
    }

    /**
     * 校验新邮箱验证码并更新用户的邮箱字段
     * 禁止直接清空已绑定邮箱；邮箱未实际变更时跳过验证与修改。
     *
     * @param user 目标用户实体
     * @param email 提交的新邮箱地址
     * @param code 对应新邮箱的换绑验证码
     */
    private void updateVerifiedEmail(SysUser user, String email, String code) {
        // 1. 禁止将已绑定的邮箱直接置空
        String currentEmail = user.getEmail();
        if (email == null) {
            if (currentEmail != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.NEW_EMAIL_REQUIRED);
            }
            return;
        }

        // 2. 统一小写后比较，若邮箱未发生变化则保留原值直接返回
        String newEmail = email.toLowerCase(Locale.ROOT);
        if (currentEmail != null && currentEmail.toLowerCase(Locale.ROOT).equals(newEmail)) {
            return;
        }

        // 3. 核销新邮箱的换绑验证码后再写入新邮箱地址
        if (code == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.EMAIL_CODE_INVALID, MessageConstant.NEW_EMAIL_CODE_REQUIRED);
        }
        captchaService.verifyEmail(newEmail, emailChangePurpose(user.getUserId()), code);
        user.setEmail(newEmail);
    }

    /**
     * 生成换绑邮箱验证码的隔离用途标识
     * 绑定当前操作者与目标用户 ID，防止不同账号间串用验证码。
     *
     * @param userId 目标用户 ID
     * @return 隔离后的验证码用途标识
     */
    private String emailChangePurpose(long userId) {
        return ICaptchaService.EMAIL_CHANGE + sessionUtils.currentUserId() + ":" + userId;
    }

    /**
     * 在换绑邮箱的同一事务内停用旧邮箱关联的邮件订阅
     *
     * @param user 已更新邮箱的用户实体
     */
    private void retireSubscriptionForEmailChange(SysUser user) {
        String email = user.getEmail();
        if (email != null) {
            email = email.strip().toLowerCase(Locale.ROOT);
        }
        subscriptionMapper.retireForEmailChange(user.getUserId(), email);
    }

    /**
     * 加载当前登录用户并校验账号状态与令牌活跃性
     *
     * @return 当前确认已启用且会话有效的用户实体
     */
    private SysUser loadCurrent() {
        long userId = sessionUtils.currentUserId();
        SysUser user = userMapper.selectById(userId);
        enabled(user);

        sessionUtils.requireActive(sessionUtils.currentToken(), userId);
        return user;
    }

    /**
     * 在调用方事务内写入新用户并登记头像文件引用
     * 若用户名或邮箱触发数据库唯一键冲突，则转换为结构化的字段冲突异常。
     *
     * @param user 待插入的用户实体
     */
    private void insertUser(SysUser user) {
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }
        fileUrls.images("USER", user.getUserId(), user.getAvatar());
    }

    /**
     * 在调用方事务内创建新用户并分配默认的启用 member 角色
     * 若系统内置 member 角色未初始化或已禁用，则抛出异常回滚整笔注册。
     *
     * @param user 待创建的注册用户实体
     */
    private void createMember(SysUser user) {
        // 1. 先保存用户以获取数据库生成的自增用户 ID
        insertUser(user);

        // 2. 分配启用的默认 member 角色，初始化不完整则回滚注册
        if (userMapper.assignMember(user.getUserId()) != 1) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.MEMBER_ROLE_UNAVAILABLE);
        }
    }

    /**
     * 将账号唯一键冲突转换为带字段明细的业务异常
     * 触发唯一冲突后回查用户名与邮箱两个字段并合并提示；若非这两个字段冲突则保留原异常抛出。
     *
     * @param user 发生冲突的用户实体
     * @param exception 数据库抛出的唯一键冲突异常
     * @return 409 字段冲突业务异常
     */
    private BusinessException identityConflict(SysUser user, DuplicateKeyException exception) {
        // 1. 重新查询具体冲突的账号字段，未命中则保留原始异常
        List<String> fields = userMapper.findIdentityConflicts(user);
        if (fields.isEmpty()) {
            throw exception;
        }

        // 2. 收集用户名或邮箱的字段级错误明细，同时冲突时合并主提示文案
        List<Result.FieldError> errors = new ArrayList<>();
        if (fields.contains("username")) {
            errors.add(new Result.FieldError("username", MessageConstant.USERNAME_ALREADY_USED));
        }
        if (fields.contains("email")) {
            errors.add(new Result.FieldError("email", MessageConstant.EMAIL_ALREADY_USED));
        }
        String message = errors.getFirst().message();
        if (errors.size() == 2) {
            message = MessageConstant.USERNAME_AND_EMAIL_ALREADY_USED;
        }
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.UNIQUE_CONFLICT, message, null, errors);
    }

    /**
     * 在调用方事务内插入第三方平台绑定记录
     * 平台身份全局唯一性以及单用户同平台唯一性均由数据库唯一索引保障。
     *
     * @param userId 本站用户 ID
     * @param source 第三方平台标识
     * @param uuid 第三方平台用户唯一标识
     */
    private void insertBinding(long userId, String source, String uuid) {
        SysUserOAuth binding = SysUserOAuth.builder()
                .userId(userId)
                .source(source)
                .uuid(uuid)
                .build();
        oauthBindingMapper.insert(binding);
    }

    /**
     * 检查排除指定平台后用户是否仍拥有其他可用的第三方登录绑定
     * 仅统计当前系统配置仍处于启用状态的平台，避免把已停用的旧绑定计为可用登录方式。
     *
     * @param userId 目标用户 ID
     * @param excludingSource 需要排除的平台标识，清除密码时传 null
     * @return 存在至少一个其他可用平台绑定返回 true，否则返回 false
     */
    private boolean hasAvailableBinding(long userId, String excludingSource) {
        List<SysUserOAuth> bindings = oauthBindingMapper.findByUser(userId);
        for (SysUserOAuth binding : bindings) {
            String source = binding.getSource();
            if (!source.equals(excludingSource) && oauthConfiguration.enabledSources().contains(source)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 校验已有密码账号的当前密码
     * 仅执行密码比对，不修改现有会话或最近认证时间。
     *
     * @param user 目标用户实体
     * @param password 客户端提交的当前明文密码
     */
    private void verifyPassword(SysUser user, String password) {
        if (password == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CURRENT_PASSWORD_REQUIRED);
        }
        if (!bcryptPasswordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.INVALID_CREDENTIALS);
        }
    }

    /**
     * 实时检查用户是否存在且处于启用状态
     * 不存在抛出 401 未认证异常，已禁用抛出 403 账号禁用异常。
     *
     * @param user 数据库查询得到的用户实体
     */
    private void enabled(SysUser user) {
        if (user == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
        }
        if (user.getStatus() != StatusConstant.ENABLED) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.ACCOUNT_DISABLED, MessageConstant.ACCOUNT_DISABLED);
        }
    }

    /**
     * 在当前登录事务内更新最近登录信息并签发新会话
     * 更新后立即回查并复核密码哈希与邮箱，防止并发改密或换绑期间签发基于旧凭据的会话。
     *
     * @param user 已通过认证的用户实体
     * @param authenticatedAt 认证完成时间戳（毫秒）
     * @param method 登录方式标识
     * @param timeoutSeconds 会话有效期（秒）
     * @return 新签发的登录会话及前端响应对象
     */
    private LoginSession createSession(SysUser user, long authenticatedAt, String method, int timeoutSeconds) {
        // 1. 提取可信代理链下的客户端 IP 与归属地（非 HTTP 内部调用留空），并更新最近登录记录
        String ip = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            ip = IpUtils.clientIp(attributes.getRequest(), authProperties.getTrustedProxies());
        }
        String location = ip == null ? null : ipLocationResolver.getIpLocation(ip);
        userMapper.updateLastLogin(user.getUserId(), ip, location);

        // 2. 回查最新用户记录并复核账号状态、密码哈希与邮箱，防范并发改密或换绑期间的竞态登录
        SysUser updated = userMapper.selectById(user.getUserId());
        enabled(updated);
        if (!Objects.equals(user.getPasswordHash(), updated.getPasswordHash())
                || !Objects.equals(user.getEmail(), updated.getEmail())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED,
                    MessageConstant.INVALID_CREDENTIALS);
        }

        // 3. 签发新会话令牌并组装登录响应视图
        String token = sessionUtils.create(user.getUserId(), authenticatedAt, method, timeoutSeconds);
        SessionVO response = SessionVO.builder()
                .expiresIn(timeoutSeconds)
                .user(view(updated))
                .build();
        return LoginSession.builder()
                .token(token)
                .response(response)
                .build();
    }

    /**
     * 将用户实体转换为本人查看的脱敏视图
     * 仅暴露允许展示的个人基础信息，不返回密码哈希等敏感字段。
     *
     * @param user 已确认存在的用户实体
     * @return 本人资料视图对象
     */
    private MeVO view(SysUser user) {
        return MeVO.builder()
                .userId(user.getUserId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .avatar(user.getAvatar())
                .intro(user.getIntro())
                .status(user.getStatus())
                .hasPassword(user.getPasswordHash() != null)
                .lastLoginTime(user.getLastLoginTime())
                .createTime(user.getCreateTime())
                .updateTime(user.getUpdateTime())
                .build();
    }

    /**
     * 校验密码的 Unicode 字符数范围与 BCrypt UTF-8 字节上限
     * 在 DTO 必填校验之外补充码点长度（8-64）及 BCrypt 72 字节截断防护。
     *
     * @param field 错误提示对应的字段名
     * @param value 待校验的明文密码，为 null 时直接放行
     */
    static void checkPassword(String field, String value) {
        if (value == null) {
            return;
        }
        int length = value.codePointCount(0, value.length());
        if (length < 8 || length > 64 || value.getBytes(StandardCharsets.UTF_8).length > 72) {
            String message = ValidationMessages.PASSWORD;
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, message, null,
                    List.of(new Result.FieldError(field, message)));
        }
    }
}
