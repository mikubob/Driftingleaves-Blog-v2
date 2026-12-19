package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.annotation.UserProfileCacheEvict;
import com.xuan.cache.UserAuthCache;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.AdminEmailCodeDTO;
import com.xuan.dto.AdminUserCreateDTO;
import com.xuan.dto.AdminUserQueryDTO;
import com.xuan.dto.AdminUserUpdateDTO;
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
import com.xuan.entity.SysUserOauth;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.integration.AuthRateLimiter;
import com.xuan.integration.IpLocationResolver;
import com.xuan.integration.JustAuthClient;
import com.xuan.integration.SessionManager.MobileDevice;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.OAuthBindingMapper;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.LoginSession;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IUserService;
import com.xuan.support.EmailCodeStore;
import com.xuan.support.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IpUtils;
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

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 用户服务实现类，管理账号资料、登录方式、角色和会话。
 * 后台写入先拿管理员保护锁，再按 ID 升序锁用户，等锁后复核权限。分配角色时再锁角色。
 * 账号与关联数据在同一事务中修改，需要撤销会话时，Redis 操作失败则回滚数据库事务。
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl extends ServiceImpl<UserMapper, SysUser> implements IUserService {

    private final UserMapper userMapper;
    private final SubscriptionMapper subscriptionMapper;
    private final OAuthBindingMapper oauthBindingMapper;
    private final AuthorizationMapper authorizationMapper;
    private final AuthorizationProvider authorizationProvider;
    private final UserAuthCache userAuthCache;
    private final BCryptPasswordEncoder bcryptPasswordEncoder;
    private final SessionManager sessionManager;
    private final JustAuthClient justAuthClient;
    private final Clock clock;
    private final EmailCodeStore emailCodeStore;
    private final AuthRateLimiter authRateLimiter;
    private final AuthProperties authProperties;
    private final IpLocationResolver ipLocationResolver;
    private final FileReferences fileReferences;

    /** AdminGuard 通过本服务核对账号状态，延迟获取以避免构造器循环依赖。 */
    private final ObjectFactory<AdminGuard> adminGuard;

    /**
     * 分页查询用户，在同一个只读事务中读取用户和全部角色，只返回允许展示的资料，不直接返回数据库实体。
     *
     * @param query 已完成入口校验的分页、字面关键词和状态过滤
     * @param roleId 已校验的可空角色 ID，包含禁用角色的关联
     * @return 同过滤条件的分页统计和脱敏资料
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<UserAdminVO> adminList(AdminUserQueryDTO query, Long roleId) {
        // 1. 核验全局查询权限，空页无需再查角色关联。
        adminGuard.getObject().requireScope("sys:user:query");
        Page<SysUser> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysUser> page = userMapper.adminPage(pagination, query, roleId);
        if (page.getRecords().isEmpty()) {
            IPage<UserAdminVO> emptyPage = page.convert(user -> adminView(user, List.of()));
            return PageResult.from(emptyPage);
        }

        // 2. 一次查出本页用户的全部角色，避免逐个用户查询。
        List<Long> userIds = page.getRecords().stream().map(SysUser::getUserId).toList();
        Map<Long, List<UserRoleVO>> rolesByUser = new HashMap<>();
        for (UserMapper.UserRoleRow row : userMapper.assignedRolesByUsers(userIds)) {
            rolesByUser.computeIfAbsent(row.getUserId(), id -> new ArrayList<>()).add(row);
        }

        // 3. 按用户组装资料，没有角色时返回空列表。
        IPage<UserAdminVO> views = page.convert(user -> {
            List<UserRoleVO> roles = rolesByUser.getOrDefault(user.getUserId(), List.of());
            return adminView(user, roles);
        });
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询用户详情，在同一个只读事务中读取资料和角色。
     *
     * @param userId 全局目标用户 ID，不作为操作者身份
     * @return 脱敏详情；不存在返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public UserAdminVO adminDetail(long userId) {
        adminGuard.getObject().requireScope("sys:user:query");
        return adminView(requireUser(userMapper.selectById(userId)));
    }

    /**
     * 查询目标账号尚有效的手机会话。
     *
     * @param userId 目标用户 ID
     * @return 当前仍有效的手机设备会话
     */
    @Override
    public List<MobileDevice> adminMobileDevices(long userId) {
        adminGuard.getObject().requireScope("sys:user:update");
        requireUser(userMapper.selectById(userId));
        return sessionManager.mobileDevices(userId);
    }

    /**
     * 锁住目标账号并复核权限后，按设备或账号撤销会话。
     *
     * @param userId 目标用户 ID
     * @param sessionId 手机会话 ID，为空时撤销账号全部会话
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.REVOKE_SESSIONS, target = "sys:user", permission = "sys:user:update", targetIdArgument = 0)
    public void adminRevokeSessions(long userId, String sessionId) {
        lockAdminTarget(userId, "sys:user:update");
        if (sessionId == null) {
            sessionManager.revokeAll(userId);
            return;
        }
        sessionManager.revokeMobileDevice(userId, sessionId);
    }

    /**
     * 创建本站密码账号，初始不分配角色，也不签发会话。
     *
     * @param request 已校验的创建字段；不接受授权和审计字段
     * @return 回查数据库审计时间后的脱敏资料，不创建会话
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "sys:user", permission = "sys:user:create")
    public UserAdminVO adminCreate(AdminUserCreateDTO request) {
        // 1. 管理写入先拿保护锁，再锁操作者，锁内重新检查身份和权限。
        lockAdminTarget(sessionManager.currentUserId(), "sys:user:create");
        UrlUtils.requireValid(request.getAvatar());

        // 2. 写入允许创建的字段，角色通过单独的授权操作分配。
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

        // 3. 回查数据库生成的时间。
        SysUser created = userMapper.selectById(user.getUserId());
        return adminView(created);
    }

    /**
     * 替换后台用户资料，状态通过批量启用或禁用入口修改。
     *
     * @param userId 目标用户 ID
     * @param request 已校验的完整资料，不含密码、用户名和角色
     * @return 更新后的资料；写入失败时整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:user", permission = "sys:user:update", targetIdArgument = 0)
    @UserProfileCacheEvict
    public UserAdminVO adminUpdate(long userId, AdminUserUpdateDTO request) {
        // 1. 先拿管理员保护锁，再按 ID 锁用户，复核操作权限。
        SysUser user = lockAdminTarget(userId, "sys:user:update");
        UrlUtils.requireValid(request.getAvatar());
        updateVerifiedEmail(user, request.getEmail(), request.getEmailCode());

        // 2. 只替换资料，保留当前状态，用户名、密码和已有角色关联都不改。
        user.setNickname(request.getNickname());
        user.setAvatar(request.getAvatar());
        user.setIntro(request.getIntro());
        try {
            userMapper.updateAdmin(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }

        // 3. 同步头像引用，停用与当前邮箱不一致的订阅。
        fileReferences.images("USER", user.getUserId(), user.getAvatar());
        retireSubscriptionForEmailChange(user);
        SysUser updated = userMapper.selectById(userId);
        return adminView(updated);
    }

    /**
     * 核对后台权限后向目标用户要绑定的新邮箱发送验证码。
     *
     * @param userId 目标用户 ID
     * @param email 待绑定的新邮箱
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendAdminEmailChangeCode(long userId, String email, HttpServletRequest request) {
        adminGuard.getObject().requireScope("sys:user:update");
        requireUser(userMapper.selectById(userId));
        authRateLimiter.email(request, email);
        emailCodeStore.send(email, emailChangePurpose(userId));
    }

    /**
     * 替换用户的全部角色，所有待分配角色都必须存在且启用。
     *
     * @param userId 目标用户 ID
     * @param request 已校验且不重复的角色 ID，空集合表示清空
     * @return 新资料；保护检查或 Redis 撤销失败使替换整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.MESSAGES}, allEntries = true)
    @OperationLog(type = OperationLogType.GRANT, target = "sys:user", permission = "sys:user:assignRole", targetIdArgument = 0)
    public UserAdminVO adminAssignRoles(long userId, UserRolesDTO request) {
        // 1. 先拿固定保护锁和升序用户锁，再查当前权限。
        SysUser user = lockAdminTarget(userId, "sys:user:assignRole");
        List<Long> next = request.getRoleIds().stream().sorted().toList();

        // 2. 用户锁之后按 ID 升序锁角色，全部存在且启用才允许分配。
        lockEnabledRoles(next);

        // 3. 角色不变时保留关联和会话，两种情况都回查最新资料。
        List<Long> previous = authorizationMapper.roleIds(userId);
        if (!previous.equals(next)) {
            replaceRoles(user, previous, next);
        }
        SysUser updated = userMapper.selectById(userId);
        return adminView(updated);
    }

    /**
     * 批量启用或禁用用户，全部目标校验完成后再写状态，实际禁用时撤销会话。
     *
     * @param items 选中的记录 ID
     * @param status 目标启用状态
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:user", permission = "sys:user:update")
    @UserProfileCacheEvict
    public void adminSetStatusBatch(List<String> items, int status) {
        // 1. 锁定管理员保护检查点、操作者及全部目标用户，复核权限。
        Map<Long, SysUser> targets = lockAdminTargets(items, "sys:user:update");

        // 2. 只更新状态发生变化的用户，记录本次禁用的账号。
        List<Long> changed = new ArrayList<>();
        for (SysUser user : targets.values()) {
            if (user.getStatus() != status) {
                changed.add(user.getUserId());
            }
        }
        if (!changed.isEmpty()) {
            userMapper.updateStatus(changed, status);
        }

        // 3. 整批禁用后仍须保留有效管理员，否则回滚本次修改。
        if (status == StatusConstant.DISABLED) {
            requireRemainingAdmin();
        }

        // 4. 提交前撤销本次禁用账号的会话，提交后清理所有目标用户的授权缓存。
        // 主动撤销本人的会话后不再复核当前 Token，否则合法的自我禁用会必然回滚。
        if (status == StatusConstant.DISABLED) {
            changed.forEach(sessionManager::revokeAll);
        }
        userAuthCache.evictAfterCommit(targets.keySet());
    }

    /**
     * 批量删除用户，先锁住用户并检查内容引用，再清理关联。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:user", permission = "sys:user:delete")
    @CacheEvict(cacheNames = CacheConstant.STATISTICS, allEntries = true)
    public void adminDeleteBatch(List<String> items) {
        // 1. 先锁用户并复核权限，仍有文章、评论、文件或留言引用时整批拒绝。
        Map<Long, SysUser> targets = lockAdminTargets(items, "sys:user:delete");
        List<Long> ids = List.copyOf(targets.keySet());
        if (userMapper.hasContentReferences(ids)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.USER_IN_USE);
        }

        // 2. 清理账号关联，历史记录仅解除用户引用。
        userMapper.deleteRoles(ids);
        userMapper.deleteOAuthBindings(ids);
        userMapper.deleteArticleLikes(ids);
        userMapper.deleteLinkQuota(ids);
        userMapper.deleteSubscription(ids);
        userMapper.clearLinkApplicant(ids);
        userMapper.clearPageViewUser(ids);
        userMapper.clearAuditUser(ids);
        userMapper.deleteByIds(ids);
        fileReferences.clearBatch("USER", ids);

        // 3. 确认还有有效管理员，再撤销被删用户的会话。授权缓存等事务提交后再清理。
        requireRemainingAdmin();
        for (long userId : targets.keySet()) {
            sessionManager.revokeAll(userId);
        }
        userAuthCache.evictAfterCommit(targets.keySet());
    }

    /**
     * 注册启用用户并分配 member，用户和角色关联要一起提交。
     *
     * @param request 已完成入口校验的注册资料，不含角色或状态
     * @return 数据库生成审计时间后的脱敏资料，不自动创建会话
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MeVO register(RegisterDTO request) {
        // 1. 验证注册邮箱，只有注册用途的验证码可以创建账号。
        emailCodeStore.verify(request.getEmail(), EmailCodeStore.REGISTER, request.getEmailCode());

        // 2. 只写注册允许的字段，密码用随机盐编码，账号状态由服务端确定。
        SysUser user = SysUser.builder()
                .username(request.getUsername())
                .nickname(request.getNickname())
                .email(request.getEmail())
                .passwordHash(bcryptPasswordEncoder.encode(request.getPassword()))
                .status(StatusConstant.ENABLED)
                .build();

        // 3. 在同一事务中创建用户并分配 member 角色，角色缺失时回滚注册。
        createMember(user);

        // 4. 回查数据库生成的时间，只返回用户资料，不自动登录。
        SysUser created = userMapper.selectById(user.getUserId());
        return view(created);
    }

    /**
     * 使用用户名和密码登录，锁前验证密码，锁后复核凭据，事务未提交时撤销新会话。
     *
     * @param request 已完成入口校验的本站登录凭据
     * @param timeoutSeconds 登录端决定的本站会话有效秒数
     * @param mobile 是否来自手机端
     * @return 独立本站会话及脱敏用户资料
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoginSession login(LoginDTO request, int timeoutSeconds, boolean mobile) {
        // 1. 锁前验证密码，账号不存在、未设置密码或密码错误统一报失败。
        SysUser candidate = userMapper.loginCredentials(request.getUsername());
        if (candidate == null || candidate.getPasswordHash() == null
                || !bcryptPasswordEncoder.matches(request.getPassword(), candidate.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.INVALID_CREDENTIALS);
        }

        // 2. 等锁期间账号可能被替换或改密，确认仍是同一账号和凭据后再发会话。
        SysUser user = userMapper.lockByUsername(request.getUsername());
        if (user == null || !candidate.getUserId().equals(user.getUserId())
                || !candidate.getPasswordHash().equals(user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.INVALID_CREDENTIALS);
        }
        enabled(user);
        String method = AuthConstant.LOGIN_PASSWORD;
        if (mobile || timeoutSeconds == SessionManager.ADMIN_TIMEOUT_SECONDS) {
            authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
            method = mobile ? SessionManager.MOBILE_PASSWORD : AuthConstant.LOGIN_ADMIN_PASSWORD;
        }
        return createSession(user, clock.millis(), method, timeoutSeconds);
    }

    /**
     * 发送注册或前台登录验证码，发送不创建账号，验证码只能用于请求指定的操作。
     *
     * @param request 邮箱及注册或登录用途
     */
    @Override
    public void sendEmailCode(EmailCodeDTO request) {
        // 1. 注册验证码按注册用途发送
        if (request.getPurpose() == EmailCodeDTO.Purpose.REGISTER) {
            emailCodeStore.send(request.getEmail(), EmailCodeStore.REGISTER);
            return;
        }

        // 2. 其他用途先确认邮箱已注册
        boolean registered = userMapper.exists(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getEmail, request.getEmail()));
        if (!registered) {
            throw unregisteredEmail();
        }
        emailCodeStore.send(request.getEmail(), EmailCodeStore.LOGIN);
    }

    /**
     * 发送后台登录验证码，邮件发送失败不会签发会话或假装成功。
     *
     * @param request 后台登录邮箱
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void sendAdminEmailCode(AdminEmailCodeDTO request) {
        SysUser user = userMapper.lockByEmail(request.getEmail());
        if (user == null) {
            throw unregisteredEmail();
        }
        enabled(user);
        authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
        emailCodeStore.send(user.getEmail(), EmailCodeStore.ADMIN_LOGIN);
    }

    /**
     * 使用邮箱验证码登录，按登录端隔离验证码，后台必须拥有入口权限。
     *
     * @param request 邮箱和登录验证码
     * @param timeoutSeconds 当前端的会话有效秒数
     * @param mobile 是否来自手机端
     * @return 当前端独立会话及用户资料
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoginSession loginEmail(EmailLoginDTO request, int timeoutSeconds, boolean mobile) {
        // 1. 锁住邮箱对应的用户，区分前台和后台验证码，未注册时作废该用途的验证码。
        SysUser user = userMapper.lockByEmail(request.getEmail());
        boolean admin = mobile || timeoutSeconds == SessionManager.ADMIN_TIMEOUT_SECONDS;
        String purpose = admin ? EmailCodeStore.ADMIN_LOGIN : EmailCodeStore.LOGIN;
        if (user == null) {
            emailCodeStore.discard(request.getEmail(), purpose);
            throw unregisteredEmail();
        }

        // 2. 验证邮箱和账号状态，后台及手机端还须检查后台入口权限。
        emailCodeStore.verify(request.getEmail(), purpose, request.getEmailCode());
        enabled(user);
        String method = AuthConstant.LOGIN_EMAIL;
        if (admin) {
            authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
            method = mobile ? SessionManager.MOBILE_EMAIL : AuthConstant.LOGIN_ADMIN_EMAIL;
        }

        // 3. 按登录端签发会话并更新最近登录记录。
        return createSession(user, clock.millis(), method, timeoutSeconds);
    }

    /**
     * 从当前会话取用户，并实时检查用户还在且已启用。
     *
     * @return 当前启用用户 ID
     * @throws BusinessException 用户不存在或账号已禁用
     */
    @Override
    public long requireCurrent() {
        // 身份从本站会话取，账号状态实时查，不能只信登录时读到的资料。
        long userId = sessionManager.currentUserId();
        enabled(userMapper.selectById(userId));
        return userId;
    }

    /** 锁内复核手机会话，只退出本次登录。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void logoutMobile() {
        SysUser user = lockCurrent();
        authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
        sessionManager.logout();
    }

    /**
     * 从同一只读快照取本人资料、全部角色关联。
     *
     * @return 脱敏资料
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MeVO me() {
        long userId = sessionManager.currentUserId();
        SysUser user = userMapper.selectById(userId);
        enabled(user);
        sessionManager.requireActive(sessionManager.currentToken(), userId);
        return view(user);
    }

    /**
     * 向当前用户要绑定的新邮箱发送验证码。
     *
     * @param email 待绑定的新邮箱
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendEmailChangeCode(String email, HttpServletRequest request) {
        long userId = requireCurrent();
        authRateLimiter.email(request, email);
        emailCodeStore.send(email, emailChangePurpose(userId));
    }

    /**
     * 修改本人资料，锁定账号后复核身份，换绑邮箱时验证新邮箱。
     *
     * @param request 已完成入口校验并保留字段出现性的 PATCH 请求
     * @return 更新后的脱敏资料
     * @throws BusinessException 头像 URL 不合法
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @UserProfileCacheEvict
    public MeVO patch(ProfilePatchDTO request) {
        // 1. 先确认本人身份并锁住用户。
        SysUser user = lockCurrent();

        // 2. 只改客户端传来的字段，头像和简介可清空。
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

        // 3. 保存资料，账号或邮箱冲突时返回对应字段的错误。
        try {
            userMapper.updateProfile(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }

        // 4. 同步头像引用和旧邮箱订阅，再回查最新资料。
        fileReferences.images("USER", user.getUserId(), user.getAvatar());
        if (request.hasEmail()) {
            retireSubscriptionForEmailChange(user);
        }
        SysUser updated = userMapper.selectById(user.getUserId());
        return view(updated);
    }

    /**
     * 设置或修改本人密码，锁内检查最近认证和原密码，撤销会话失败则回滚。
     *
     * @param request 已完成入口长度校验的新密码及条件必填的当前密码
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void setPassword(PasswordSetDTO request) {
        // 1. 先锁本人，再查这枚 Token 的最近认证；第一次设密码必须来自 OAuth 登录。
        SysUser user = lockCurrent();
        sessionManager.requireRecent(sessionManager.currentToken(), user.getUserId(), user.getPasswordHash() == null);

        // 2. 按原来有没有密码分别检查，已有密码时不能靠漏传旧密码绕过验证。
        if (user.getPasswordHash() == null) {
            if (request.hasCurrentPassword()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CURRENT_PASSWORD_UNEXPECTED);
            }
        } else {
            verifyPassword(user, request.getCurrentPassword());
        }

        // 3. 写入新密码哈希后撤销全部会话，Redis 失败就回滚数据库修改。
        userMapper.updatePassword(user.getUserId(), bcryptPasswordEncoder.encode(request.getNewPassword()));
        sessionManager.revokeAll(user.getUserId());
    }

    /**
     * 清除本人密码，必须保留可用的平台登录方式，撤销会话失败则回滚。
     *
     * @param request 已完成入口校验的当前密码
     * @throws BusinessException 尚无密码、凭据错误或清除后没有可用登录方式
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void clearPassword(PasswordClearDTO request) {
        // 1. 同一用户锁内检查最近认证、是否已有密码和密码是否正确。
        SysUser user = lockCurrent();
        sessionManager.requireRecent(sessionManager.currentToken(), user.getUserId(), false);
        if (user.getPasswordHash() == null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.PASSWORD_NOT_SET);
        }
        verifyPassword(user, request.getCurrentPassword());

        // 2. 只有配置可用的平台绑定才算其他登录方式，不能清掉最后一种。
        if (!hasAvailableBinding(user.getUserId(), null)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "LAST_LOGIN_METHOD", MessageConstant.LOGIN_METHOD_REQUIRED);
        }

        // 3. 密码要真正清成 NULL，数据库提交前再撤销全部本站会话。
        userMapper.updatePassword(user.getUserId(), null);
        sessionManager.revokeAll(user.getUserId());
    }

    /**
     * 获取本人当前还能用的平台绑定，不返回第三方身份标识。
     *
     * @return 按 source 升序的绑定平台和创建时间，无可用绑定时为空列表
     */
    @Override
    public List<OAuthBindingVO> bindings() {
        long userId = requireCurrent();
        List<SysUserOauth> bindings = oauthBindingMapper.findByUser(userId);
        return bindings.stream()
                .filter(binding -> justAuthClient.enabledSources().contains(binding.getSource()))
                .map(binding -> OAuthBindingVO.builder()
                        .source(binding.getSource())
                        .createTime(binding.getCreateTime())
                        .build()).toList();
    }

    /**
     * 解除本人平台绑定，保留至少一种可用登录方式，撤销会话失败则回滚。
     *
     * @param source 待解绑的平台标识，必须在服务端启用的名单中
     * @throws BusinessException 未绑定该平台或解绑将移除最后一种可用登录方式
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void unbind(String source) {
        // 1. 先看平台是否可用，再锁本人并检查最近认证。
        justAuthClient.requireEnabled(source);
        SysUser user = lockCurrent();
        sessionManager.requireRecent(sessionManager.currentToken(), user.getUserId(), false);

        // 2. 锁内确认绑定还在，移除后也得有可用登录方式。
        List<SysUserOauth> bindings = oauthBindingMapper.findByUser(user.getUserId());
        if (bindings.stream().noneMatch(binding -> source.equals(binding.getSource()))) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.OAUTH_BINDING_NOT_FOUND);
        }
        if (user.getPasswordHash() == null && !hasAvailableBinding(user.getUserId(), source)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "LAST_LOGIN_METHOD", MessageConstant.LOGIN_METHOD_REQUIRED);
        }

        // 3. 用户和平台一起限制删除目标，全部会话撤销成功后才能提交。
        oauthBindingMapper.deleteBinding(user.getUserId(), source);
        sessionManager.revokeAll(user.getUserId());
    }

    /**
     * 只按已验证的平台身份找启用用户，未绑定时要求先完成邮箱注册，不能绕过注册校验。
     *
     * @param source 服务端确认的平台标识
     * @param uuid 已由平台验证的身份标识，原样保留
     * @return 平台身份对应的启用用户 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long resolveOAuth(String source, String uuid) {
        // 1. 仅按平台和已验证的身份标识查找绑定。
        SysUserOauth existing = oauthBindingMapper.findIdentity(source, uuid);
        if (existing == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), "OAUTH_NOT_BOUND", MessageConstant.OAUTH_REGISTRATION_REQUIRED);
        }

        // 2. 锁住用户后重查绑定归属，防止等待期间已经解绑。
        SysUser user = userMapper.lockById(existing.getUserId());
        enabled(user);
        SysUserOauth current = oauthBindingMapper.findIdentity(source, uuid);
        if (current == null || !current.getUserId().equals(user.getUserId())) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.OAUTH_BINDING_CHANGED);
        }
        return user.getUserId();
    }

    /**
     * 绑定已验证的平台身份，锁内复核原会话，重复绑定同一身份时返回已有记录。
     *
     * @param userId 发起 BIND 时从本站会话保存的用户 ID
     * @param tokenHash 发起时原 Token 的摘要，用于重新检查有效性和最近认证
     * @param source 已验证的平台标识
     * @param uuid 平台确认的原样身份标识
     * @return 绑定平台及数据库生成的创建时间
     * @throws BusinessException 原身份或会话失效，或者第三方绑定冲突
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OAuthBindingVO bindOAuth(long userId, String tokenHash, String source, String uuid) {
        // 1. 锁目标用户后重查原会话，平台回调不能自行切换本站账号。
        enabled(userMapper.lockById(userId));
        sessionManager.originalToken(userId, tokenHash);

        // 2. 同一身份重复绑定可以成功，同平台另一个身份不能覆盖已有绑定。
        List<SysUserOauth> bindings = oauthBindingMapper.findByUser(userId);
        for (SysUserOauth binding : bindings) {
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

        // 3. 数据库唯一键防止身份转移，冲突就报绑定失败并回滚。
        try {
            insertBinding(userId, source, uuid);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "OAUTH_BIND_CONFLICT", MessageConstant.OAUTH_IDENTITY_ALREADY_BOUND);
        }

        // 4. 只返回平台和数据库生成的绑定时间，不带 uuid。
        SysUserOauth saved = oauthBindingMapper.findByUser(userId).stream()
                .filter(binding -> source.equals(binding.getSource()))
                .findFirst()
                .orElseThrow();
        return OAuthBindingVO.builder()
                .source(source)
                .createTime(saved.getCreateTime())
                .build();
    }

    /**
     * 用户锁内重查账号状态和绑定归属，再发第三方登录会话；认证时间沿用平台验证时刻，兑换等待不能续期，提交失败就撤销新 Token。
     *
     * @param userId 已消费 LOGIN 票据关联的用户 ID
     * @param source 票据记录的平台标识
     * @param uuid 票据记录的已验证平台身份
     * @param authenticatedAt 平台验证成功时的毫秒时间戳
     * @param timeoutSeconds 兑换端决定的本站会话有效秒数
     * @return 独立本站会话及脱敏用户资料
     * @throws BusinessException 用户不可用或原平台身份已解绑
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoginSession loginOAuth(long userId, String source, String uuid, long authenticatedAt, int timeoutSeconds) {
        // 1. 兑换时重新锁用户并查状态，不能只信回调时查到的结果。
        SysUser user = userMapper.lockById(userId);
        enabled(user);

        // 2. 再查原身份是否仍属于这个用户，旧票据不能恢复已经解绑的身份。
        SysUserOauth binding = oauthBindingMapper.findIdentity(source, uuid);
        if (binding == null || !binding.getUserId().equals(userId)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), "OAUTH_STATE_INVALID", MessageConstant.OAUTH_IDENTITY_UNBOUND);
        }

        // 3. 后台登录还要检查后台入口权限，认证时间以平台验证成功为准。
        boolean admin = timeoutSeconds == SessionManager.ADMIN_TIMEOUT_SECONDS;
        if (admin) {
            authorizationProvider.requireScope(userId, AuthConstant.PERM_ADMIN_ACCESS);
        }
        String method = admin ? AuthConstant.LOGIN_ADMIN_OAUTH : AuthConstant.LOGIN_OAUTH;
        return createSession(user, authenticatedAt, method, timeoutSeconds);
    }

    /**
     * 查询当前启用用户的角色、权限及数据范围。
     *
     * @return 当前用户权限能力视图
     */
    @Override
    public CapabilitiesVO currentCapabilities() {
        return authorizationProvider.capabilities(requireCurrent());
    }

    /**
     * 查询当前用户可访问的菜单树。
     *
     * @return 菜单树列表
     */
    @Override
    public List<MenuNodeVO> currentMenus() {
        return authorizationProvider.menus(requireCurrent());
    }

    /** 先锁固定管理员角色行，防止并发写入同时通过最后有效管理员检查。 */
    private void lockAdminGuard() {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ADMIN_ROLE_NOT_INITIALIZED);
        }
    }

    /**
     * 后台鉴权通过后再报告目标是否存在，避免泄露账号信息。
     *
     * @param user 目标账号查询结果
     * @return 已存在的账号，允许处于禁用状态
     */
    private SysUser requireUser(SysUser user) {
        if (user == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.USER_NOT_FOUND);
        }
        return user;
    }

    /**
     * 空集合表示清空授权，无需锁候选角色。
     *
     * @param roleIds 升序排列的目标角色 ID
     */
    private void lockEnabledRoles(List<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return;
        }
        List<SysRole> roles = userMapper.lockRoles(roleIds);
        if (roles.size() != roleIds.size() || roles.stream().anyMatch(role -> role.getStatus() != StatusConstant.ENABLED)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ROLE_IDS);
        }
    }

    /**
     * 替换角色后按最终授权检查管理员，再撤销全部会话。撤销失败时回滚角色变更。
     *
     * @param user 已锁定的目标用户
     * @param previous 原角色 ID
     * @param next 已核验的目标角色 ID
     */
    private void replaceRoles(SysUser user, List<Long> previous, List<Long> next) {
        // 1. 用新角色集合替换原授权
        long userId = user.getUserId();
        userMapper.deleteRoles(List.of(userId));
        if (!next.isEmpty()) {
            userMapper.insertRoles(userId, next);
        }
        // 2. 移除管理员角色时确保仍有可用管理员
        if (user.getStatus() == StatusConstant.ENABLED
                && previous.contains(AuthConstant.ROLE_ADMIN_ID)
                && !next.contains(AuthConstant.ROLE_ADMIN_ID)) {
            requireRemainingAdmin();
        }
        // 3. 撤销会话并安排提交后清除授权缓存
        sessionManager.revokeAll(userId);
        userAuthCache.evictAfterCommit(userId);
    }

    /**
     * 固定保护锁后升序锁操作者及全部目标，等待结束后复核权限和存在性。
     *
     * @param items 选中的记录 ID
     * @param permission 本次操作的业务权限
     * @return 按数值升序排列的已锁定用户，任一校验失败均不写入
     */
    private Map<Long, SysUser> lockAdminTargets(List<String> items, String permission) {
        // 1. 锁定管理员保护检查点，并将操作者与全部目标用户按 ID 升序加锁。
        adminGuard.getObject().requireScope(permission);
        lockAdminGuard();
        List<Long> ids = BatchUtils.ids(items);
        Map<Long, SysUser> locked = lockUsers(ids, permission);

        // 2. 逐项检查目标存在性，全部通过后再返回给调用方写入。
        Map<Long, SysUser> targets = new LinkedHashMap<>();
        for (long userId : ids) {
            SysUser user = requireUser(locked.get(userId));
            targets.put(userId, user);
        }
        return targets;
    }

    /**
     * 管理写入先锁固定保护行，再升序锁操作者和目标用户，最后重查身份和权限。
     *
     * @param userId 目标用户 ID，创建时传操作者自身
     * @param permission 必要持有的具体业务权限
     * @return 已锁定的目标用户，不存在时在权限检查后返回 404
     */
    private SysUser lockAdminTarget(long userId, String permission) {
        lockAdminGuard();
        Map<Long, SysUser> locked = lockUsers(List.of(userId), permission);
        return requireUser(locked.get(userId));
    }

    /**
     * 操作者可能包含在目标中，合并去重后按 ID 升序加锁，避免相互操作时死锁。
     * 等锁期间原会话可能失效，拿齐锁后先复核授权，再由调用方处理缺失的目标。
     *
     * @param targetIds 本次操作的目标用户 ID
     * @param permission 业务权限码，SELF 不缩小全局用户管理范围
     * @return 已锁定的操作者和目标用户，缺失的用户对应 null
     */
    private Map<Long, SysUser> lockUsers(List<Long> targetIds, String permission) {
        // 1. 按编号顺序锁定操作人和目标用户
        Set<Long> ids = new TreeSet<>(targetIds);
        ids.add(sessionManager.currentUserId());
        Map<Long, SysUser> locked = new HashMap<>();
        for (SysUser user : userMapper.lockUsers(List.copyOf(ids))) {
            locked.put(user.getUserId(), user);
        }
        // 2. 锁定后复核操作权限
        adminGuard.getObject().requireScope(permission);
        return locked;
    }

    /**
     * 检查修改后还剩多少有效管理员，调用方必须先拿到固定角色保护锁。
     *
     * @throws BusinessException 本次变更将失去最后有效管理员，触发数据库回滚
     */
    private void requireRemainingAdmin() {
        if (userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.LAST_ADMIN, MessageConstant.LAST_ADMIN_REQUIRED);
        }
    }

    /**
     * 只返回约定的后台用户资料，全部已分配角色都保留，包括禁用角色。
     *
     * @param user 当前内部用户实体
     * @return 不含密码哈希、第三方身份和 Token 的后台资料
     */
    private UserAdminVO adminView(SysUser user) {
        List<UserRoleVO> roles = userMapper.assignedRoles(user.getUserId());
        return adminView(user, roles);
    }

    /**
     * 使用预加载的角色集合组装后台用户资料，避免分页列表逐行查角色。
     *
     * @param user 当前内部用户实体
     * @param roles 预加载的用户角色列表
     * @return 不含密码哈希、第三方身份和 Token 的后台资料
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
     * 提示邮箱未注册，仍按登录失败计数。
     *
     * @return 按凭据失败计数的认证异常
     */
    private BusinessException unregisteredEmail() {
        return new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.EMAIL_NOT_REGISTERED);
    }

    /**
     * 验证新邮箱后再更新绑定，邮箱不变时保留原值。
     *
     * @param user 当前事务内的用户资料
     * @param email 待绑定的新邮箱
     * @param code 换绑邮箱验证码
     */
    private void updateVerifiedEmail(SysUser user, String email, String code) {
        // 1. 禁止直接清空已绑定的邮箱
        String currentEmail = user.getEmail();
        if (email == null) {
            if (currentEmail != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.NEW_EMAIL_REQUIRED);
            }
            return;
        }
        // 2. 比较规范化后的地址，跳过未变更项
        String newEmail = email.toLowerCase(Locale.ROOT);
        if (currentEmail != null && currentEmail.toLowerCase(Locale.ROOT).equals(newEmail)) {
            return;
        }
        // 3. 验证新邮箱的验证码后再更新
        if (code == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.EMAIL_CODE_INVALID, MessageConstant.NEW_EMAIL_CODE_REQUIRED);
        }
        emailCodeStore.verify(newEmail, emailChangePurpose(user.getUserId()), code);
        user.setEmail(newEmail);
    }

    /**
     * 换绑验证码按操作者和目标用户隔离。
     *
     * @param userId 目标用户 ID
     * @return 与本次换绑双方关联的验证码用途
     */
    private String emailChangePurpose(long userId) {
        return EmailCodeStore.EMAIL_CHANGE + sessionManager.currentUserId() + ":" + userId;
    }

    /**
     * 在保存邮箱的事务内停用旧邮箱订阅。
     *
     * @param user 当前事务内的用户资料
     */
    private void retireSubscriptionForEmailChange(SysUser user) {
        String email = user.getEmail();
        if (email != null) {
            email = email.strip().toLowerCase(Locale.ROOT);
        }
        subscriptionMapper.retireForEmailChange(user.getUserId(), email);
    }

    /**
     * 锁住当前会话用户，等锁拿到后再查账号状态和 Token 归属。
     *
     * @return 当前启用用户的内部实体
     * @throws BusinessException 账号不可用或等待锁期间会话已撤销
     */
    private SysUser lockCurrent() {
        // 1. 从当前会话找到用户并锁住，不能用客户端给的目标 ID。
        long userId = sessionManager.currentUserId();
        SysUser user = userMapper.lockById(userId);
        enabled(user);

        // 2. 等行锁时可能已经退出登录，拿到锁后必须再查 Token。
        sessionManager.requireActive(sessionManager.currentToken(), userId);
        return user;
    }

    /** 在调用方事务内写入账号，取得生成的用户 ID 后登记头像引用。 */
    private void insertUser(SysUser user) {
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }
        fileReferences.images("USER", user.getUserId(), user.getAvatar());
    }

    /**
     * 调用方事务里创建用户并分配启用的 member，初始化角色缺了就全部回滚。
     *
     * @param user 待创建的内部用户实体，插入后填入生成的用户 ID
     */
    private void createMember(SysUser user) {
        // 1. 先保存用户，拿数据库自增 ID 来写角色关联。
        insertUser(user);

        // 2. 只分配启用的 member，初始化不完整就让整个注册失败。
        if (userMapper.assignMember(user.getUserId()) != 1) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.MEMBER_ROLE_UNAVAILABLE);
        }
    }

    /**
     * 唯一键拒绝写入后再查两个字段，合并提示；未查到账号字段冲突时保留原异常。
     *
     * @param user 写入失败的用户资料，修改时排除自己的 ID
     * @param exception 数据库原始唯一冲突，不把其中的 SQL 或输入返回给用户
     * @return 带冲突字段的业务错误，由原事务回滚本次操作
     */
    private BusinessException identityConflict(SysUser user, DuplicateKeyException exception) {
        // 1. 重新查询冲突字段
        List<String> fields = userMapper.findIdentityConflicts(user);
        if (fields.isEmpty()) {
            throw exception;
        }

        // 2. 按字段生成错误提示
        List<Result.FieldError> errors = new ArrayList<>();
        if (fields.contains("username")) {
            errors.add(new Result.FieldError("username", MessageConstant.USERNAME_ALREADY_USED));
        }
        if (fields.contains("email")) {
            errors.add(new Result.FieldError("email", MessageConstant.EMAIL_ALREADY_USED));
        }
        // 3. 同时冲突时合并提示
        String message = errors.getFirst().message();
        if (errors.size() == 2) {
            message = MessageConstant.USERNAME_AND_EMAIL_ALREADY_USED;
        }
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.UNIQUE_CONFLICT, message, null, errors);
    }

    /**
     * 调用方事务里插入平台绑定，身份及用户、平台组合都由数据库唯一键防重复。
     *
     * @param userId 服务端已确认的绑定用户 ID
     * @param source 已验证的平台标识
     * @param uuid 平台确认的原样身份标识
     */
    private void insertBinding(long userId, String source, String uuid) {
        SysUserOauth binding = SysUserOauth.builder()
                .userId(userId)
                .source(source)
                .uuid(uuid)
                .build();
        oauthBindingMapper.insert(binding);
    }

    /**
     * 调用方持有用户锁时，检查排除这个平台后是否还有配置可用的绑定。
     *
     * @param userId 已锁定的用户 ID
     * @param excludingSource 待解绑的平台；null 表示不排除任何平台
     * @return 是否至少保留一个启用且配置完整的平台绑定
     */
    private boolean hasAvailableBinding(long userId, String excludingSource) {
        // 先排除待解绑平台，再看剩下的平台配置是否可用，不能只数绑定行数。
        List<SysUserOauth> bindings = oauthBindingMapper.findByUser(userId);
        for (SysUserOauth binding : bindings) {
            String source = binding.getSource();
            if (!source.equals(excludingSource) && justAuthClient.enabledSources().contains(source)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 已有密码的账号要验证当前密码，这里不改会话或认证时间。
     *
     * @param user 已确认拥有密码的内部用户实体
     * @param password 请求提供的当前密码，不 trim 或截断
     * @throws BusinessException 未提供当前密码或密码不匹配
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
     * 检查用户现在是否存在且启用，不能只信登录时的状态。
     *
     * @param user 当前数据库查询结果，允许为 null
     * @throws BusinessException 用户不存在或账号已禁用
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
     * 调用方持有用户锁，在同一事务里发会话并更新最近登录时间。
     *
     * @param user 已锁定且确认启用的用户实体
     * @param authenticatedAt 本次凭据验证成功的毫秒时间戳
     * @param method 当前 Token 的密码、邮箱或第三方认证方式，后台使用独立标记
     * @param timeoutSeconds 当前登录端的固定有效秒数
     * @return 事务成功提交后可返回客户端的独立会话与脱敏资料
     */
    private LoginSession createSession(SysUser user, long authenticatedAt, String method, int timeoutSeconds) {
        // 1. 用户锁内发独立 Token，会话组件同时登记事务失败时的清理。
        String token = sessionManager.create(user.getUserId(), authenticatedAt, method, timeoutSeconds);

        // 2. 登录入口共用这里，IP 只从可信代理链取；内部非 HTTP 调用没有请求地址。
        String ip = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            ip = IpUtils.clientIp(attributes.getRequest(), authProperties.getTrustedProxies());
        }
        String location = ip == null ? null : ipLocationResolver.getIpLocation(ip);
        userMapper.updateLastLogin(user.getUserId(), ip, location);

        // 3. 回查登录后的用户资料，令牌和对外返回的会话信息分开保存。
        SysUser updated = userMapper.selectById(user.getUserId());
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
     * 从内部用户实体里只取本人资料，不带密码哈希等敏感字段。
     *
     * @param user 已查询到的内部用户实体
     * @return 可对外返回的本人资料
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
}
