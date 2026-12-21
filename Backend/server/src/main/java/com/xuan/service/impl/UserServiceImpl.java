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

/** 用户服务实现类，管理账号资料、登录方式、角色和会话。 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements IUserService {

    private final UserMapper userMapper;
    private final SubscriptionMapper subscriptionMapper;
    private final OAuthBindingMapper oauthBindingMapper;
    private final AuthorizationMapper authorizationMapper;
    private final AuthorizationProvider authorizationProvider;
    private final AuthorizationService authorizationService;
    private final BCryptPasswordEncoder bcryptPasswordEncoder;
    private final SessionUtils sessionUtils;
    private final OAuthConfiguration oauthConfiguration;
    private final Clock clock;
    private final ICaptchaService captchaService;
    private final RateLimitConfiguration rateLimits;
    private final AuthProperties authProperties;
    private final IpLocationResolver ipLocationResolver;
    private final FileUrlUtils fileUrls;

    /** AdminGuard 通过本服务核对账号状态，延迟获取以避免构造器循环依赖。 */
    private final ObjectFactory<AdminGuard> adminGuard;

    /** 分页查询用户，在同一个只读事务中读取用户和全部角色，只返回允许展示的资料，不直接返回数据库实体。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<UserAdminVO> adminList(AdminUserQueryDTO query, Long roleId) {
        // 核验全局查询权限，空页无需再查角色关联。
        adminGuard.getObject().requireScope("sys:user:query");
        Page<SysUser> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysUser> page = userMapper.adminPage(pagination, query, roleId);
        if (page.getRecords().isEmpty()) {
            IPage<UserAdminVO> emptyPage = page.convert(user -> adminView(user, List.of()));
            return PageResult.from(emptyPage);
        }

        // 一次查出本页用户的全部角色，避免逐个用户查询。
        List<Long> userIds = page.getRecords().stream().map(SysUser::getUserId).toList();
        Map<Long, List<UserRoleVO>> rolesByUser = new HashMap<>();
        for (UserMapper.UserRoleRow row : userMapper.assignedRolesByUsers(userIds)) {
            rolesByUser.computeIfAbsent(row.getUserId(), id -> new ArrayList<>()).add(row);
        }

        // 按用户组装资料，没有角色时返回空列表。
        IPage<UserAdminVO> views = page.convert(user -> {
            List<UserRoleVO> roles = rolesByUser.getOrDefault(user.getUserId(), List.of());
            return adminView(user, roles);
        });
        return PageResult.from(views);
    }

    /** 根据 ID 查询用户详情，在同一个只读事务中读取资料和角色。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public UserAdminVO adminDetail(long userId) {
        adminGuard.getObject().requireScope("sys:user:query");
        return adminView(requireUser(userMapper.selectById(userId)));
    }

    /** 查询目标账号尚有效的手机会话。 */
    @Override
    public List<MobileDevice> adminMobileDevices(long userId) {
        adminGuard.getObject().requireScope("sys:user:update");
        requireUser(userMapper.selectById(userId));
        return sessionUtils.mobileDevices(userId);
    }

    /** 确认操作权限和目标账号后，按设备或账号撤销会话。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.REVOKE_SESSIONS, target = "sys:user", permission = "sys:user:update", targetIdArgument = 0)
    public void adminRevokeSessions(long userId, String sessionId) {
        requireAdminTarget(userId, "sys:user:update");
        if (sessionId == null) {
            sessionUtils.revokeAll(userId);
            return;
        }
        sessionUtils.revokeMobileDevice(userId, sessionId);
    }

    /** 创建本站密码账号，初始不分配角色，也不签发会话。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:user", permission = "sys:user:create")
    public UserAdminVO adminCreate(AdminUserCreateDTO request) {
        checkPassword("password", request.getPassword());
        adminGuard.getObject().requireScope("sys:user:create");
        UrlUtils.requireValid(request.getAvatar());

        // 写入允许创建的字段，角色通过单独的授权操作分配。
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

        // 回查数据库生成的时间。
        SysUser created = userMapper.selectById(user.getUserId());
        return adminView(created);
    }

    /** 替换后台用户资料，状态通过批量启用或禁用入口修改。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:user", permission = "sys:user:update", targetIdArgument = 0)
    @UserProfileCacheEvict
    public UserAdminVO adminUpdate(long userId, AdminUserUpdateDTO request) {
        SysUser user = requireAdminTarget(userId, "sys:user:update");
        UrlUtils.requireValid(request.getAvatar());
        updateVerifiedEmail(user, request.getEmail(), request.getEmailCode());

        // 只替换资料，保留当前状态，用户名、密码和已有角色关联都不改。
        user.setNickname(request.getNickname());
        user.setAvatar(request.getAvatar());
        user.setIntro(request.getIntro());
        try {
            userMapper.updateAdmin(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }

        // 同步头像引用，停用与当前邮箱不一致的订阅。
        fileUrls.images("USER", user.getUserId(), user.getAvatar());
        retireSubscriptionForEmailChange(user);
        SysUser updated = userMapper.selectById(userId);
        return adminView(updated);
    }

    /** 核对后台权限后向目标用户要绑定的新邮箱发送验证码。 */
    @Override
    public void sendAdminEmailChangeCode(long userId, String email, HttpServletRequest request) {
        adminGuard.getObject().requireScope("sys:user:update");
        requireUser(userMapper.selectById(userId));
        rateLimits.email(request, email);
        captchaService.sendEmail(email, emailChangePurpose(userId));
    }

    /** 替换用户的全部角色，所有待分配角色都必须存在且启用。 */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.MESSAGES}, allEntries = true)
    @OperationLog(type = OperationLogType.GRANT, target = "sys:user", permission = "sys:user:assignRole", targetIdArgument = 0)
    public UserAdminVO adminAssignRoles(long userId, UserRolesDTO request) {
        lockAdminGuard();
        SysUser user = requireAdminTarget(userId, "sys:user:assignRole");
        List<Long> next = request.getRoleIds().stream().sorted().toList();

        requireEnabledRoles(next);

        // 角色不变时保留关联和会话，两种情况都回查最新资料。
        List<Long> previous = authorizationMapper.roleIds(userId);
        if (!previous.equals(next)) {
            replaceRoles(user, previous, next);
        }
        SysUser updated = userMapper.selectById(userId);
        return adminView(updated);
    }

    /** 批量启用或禁用用户，全部目标校验完成后再写状态，实际禁用时撤销会话。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:user", permission = "sys:user:update")
    @UserProfileCacheEvict
    public void adminSetStatusBatch(List<String> items, int status) {
        Map<Long, SysUser> targets = requireAdminTargets(items, "sys:user:update");

        // 只更新状态发生变化的用户，记录本次禁用的账号。
        List<Long> changed = new ArrayList<>();
        for (SysUser user : targets.values()) {
            if (user.getStatus() != status) {
                changed.add(user.getUserId());
            }
        }
        if (!changed.isEmpty()) {
            userMapper.updateStatus(changed, status);
        }

        // 整批禁用后仍须保留有效管理员，否则回滚本次修改。
        if (status == StatusConstant.DISABLED) {
            requireRemainingAdmin();
        }

        // 提交前撤销本次禁用账号的会话，提交后清理所有目标用户的授权缓存。
        // 主动撤销本人的会话后不再复核当前 Token，否则合法的自我禁用会必然回滚。
        if (status == StatusConstant.DISABLED) {
            changed.forEach(sessionUtils::revokeAll);
        }
        authorizationService.evictAfterCommit(targets.keySet());
    }

    /** 批量删除用户，先检查内容引用，再清理关联。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:user", permission = "sys:user:delete")
    @CacheEvict(cacheNames = CacheConstant.STATISTICS, allEntries = true)
    public void adminDeleteBatch(List<String> items) {
        Map<Long, SysUser> targets = requireAdminTargets(items, "sys:user:delete");
        List<Long> ids = List.copyOf(targets.keySet());
        if (userMapper.hasContentReferences(ids)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.USER_IN_USE);
        }

        // 清理账号关联，历史记录仅解除用户引用。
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

        // 确认还有有效管理员，再撤销被删用户的会话。授权缓存等事务提交后再清理。
        requireRemainingAdmin();
        for (long userId : targets.keySet()) {
            sessionUtils.revokeAll(userId);
        }
        authorizationService.evictAfterCommit(targets.keySet());
    }

    /** 注册启用用户并分配 member，用户和角色关联要一起提交。 */
    @Override
    @Transactional
    public MeVO register(RegisterDTO request) {
        checkPassword("password", request.getPassword());
        // 验证注册邮箱，只有注册用途的验证码可以创建账号。
        captchaService.verifyEmail(request.getEmail(), ICaptchaService.REGISTER, request.getEmailCode());

        // 只写注册允许的字段，密码用随机盐编码，账号状态由服务端确定。
        SysUser user = SysUser.builder()
                .username(request.getUsername())
                .nickname(request.getNickname())
                .email(request.getEmail())
                .passwordHash(bcryptPasswordEncoder.encode(request.getPassword()))
                .status(StatusConstant.ENABLED)
                .build();

        // 在同一事务中创建用户并分配 member 角色，角色缺失时回滚注册。
        createMember(user);

        // 回查数据库生成的时间，只返回用户资料，不自动登录。
        SysUser created = userMapper.selectById(user.getUserId());
        return view(created);
    }

    /** 使用用户名和密码登录，事务未提交时撤销新会话。 */
    @Override
    @Transactional
    public LoginSession login(LoginDTO request, int timeoutSeconds, boolean mobile) {
        checkPassword("password", request.getPassword());
        SysUser user = userMapper.loginCredentials(request.getUsername());
        if (user == null || user.getPasswordHash() == null
                || !bcryptPasswordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.INVALID_CREDENTIALS);
        }

        enabled(user);
        String method = AuthConstant.LOGIN_PASSWORD;
        if (mobile || timeoutSeconds == SessionUtils.ADMIN_TIMEOUT_SECONDS) {
            authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
            method = mobile ? SessionUtils.MOBILE_PASSWORD : AuthConstant.LOGIN_ADMIN_PASSWORD;
        }
        return createSession(user, clock.millis(), method, timeoutSeconds);
    }

    /** 发送注册或前台登录验证码，发送不创建账号，验证码只能用于请求指定的操作。 */
    @Override
    public void sendEmailCode(EmailCodeDTO request) {
        // 注册验证码按注册用途发送
        if (request.getPurpose() == EmailCodePurpose.REGISTER) {
            captchaService.sendEmail(request.getEmail(), ICaptchaService.REGISTER);
            return;
        }

        // 其他用途先确认邮箱已注册
        boolean registered = userMapper.exists(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getEmail, request.getEmail()));
        if (!registered) {
            throw unregisteredEmail();
        }
        captchaService.sendEmail(request.getEmail(), ICaptchaService.LOGIN);
    }

    /** 发送后台登录验证码，邮件发送失败不会签发会话或假装成功。 */
    @Override
    @Transactional
    public void sendAdminEmailCode(EmailAddressDTO request) {
        SysUser user = userMapper.byEmail(request.getEmail());
        if (user == null) {
            throw unregisteredEmail();
        }
        enabled(user);
        authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
        captchaService.sendEmail(user.getEmail(), ICaptchaService.ADMIN_LOGIN);
    }

    /** 使用邮箱验证码登录，按登录端隔离验证码，后台必须拥有入口权限。 */
    @Override
    @Transactional
    public LoginSession loginEmail(EmailLoginDTO request, int timeoutSeconds, boolean mobile) {
        SysUser user = userMapper.byEmail(request.getEmail());
        boolean admin = mobile || timeoutSeconds == SessionUtils.ADMIN_TIMEOUT_SECONDS;
        String purpose = admin ? ICaptchaService.ADMIN_LOGIN : ICaptchaService.LOGIN;
        if (user == null) {
            captchaService.discardEmail(request.getEmail(), purpose);
            throw unregisteredEmail();
        }

        // 验证邮箱和账号状态，后台及手机端还须检查后台入口权限。
        captchaService.verifyEmail(request.getEmail(), purpose, request.getEmailCode());
        enabled(user);
        String method = AuthConstant.LOGIN_EMAIL;
        if (admin) {
            authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
            method = mobile ? SessionUtils.MOBILE_EMAIL : AuthConstant.LOGIN_ADMIN_EMAIL;
        }

        // 按登录端签发会话并更新最近登录记录。
        return createSession(user, clock.millis(), method, timeoutSeconds);
    }

    /** 从当前会话取用户，并实时检查用户还在且已启用。 */
    @Override
    public long requireCurrent() {
        // 身份从本站会话取，账号状态实时查，不能只信登录时读到的资料。
        long userId = sessionUtils.currentUserId();
        enabled(userMapper.selectById(userId));
        return userId;
    }

    /** 复核手机会话，只退出本次登录。 */
    @Override
    @Transactional
    public void logoutMobile() {
        SysUser user = loadCurrent();
        authorizationProvider.requireScope(user.getUserId(), AuthConstant.PERM_ADMIN_ACCESS);
        sessionUtils.logout();
    }

    /** 从同一只读快照取本人资料、全部角色关联。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MeVO me() {
        long userId = sessionUtils.currentUserId();
        SysUser user = userMapper.selectById(userId);
        enabled(user);
        sessionUtils.requireActive(sessionUtils.currentToken(), userId);
        return view(user);
    }

    /** 向当前用户要绑定的新邮箱发送验证码。 */
    @Override
    public void sendEmailChangeCode(String email, HttpServletRequest request) {
        long userId = requireCurrent();
        rateLimits.email(request, email);
        captchaService.sendEmail(email, emailChangePurpose(userId));
    }

    /** 修改本人资料，核实身份，换绑邮箱时验证新邮箱。 */
    @Override
    @Transactional
    @UserProfileCacheEvict
    public MeVO patch(ProfilePatchDTO request) {
        SysUser user = loadCurrent();

        // 只改客户端传来的字段，头像和简介可清空。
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

        // 保存资料，账号或邮箱冲突时返回对应字段的错误。
        try {
            userMapper.updateProfile(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }

        // 同步头像引用和旧邮箱订阅，再回查最新资料。
        fileUrls.images("USER", user.getUserId(), user.getAvatar());
        if (request.hasEmail()) {
            retireSubscriptionForEmailChange(user);
        }
        SysUser updated = userMapper.selectById(user.getUserId());
        return view(updated);
    }

    /** 设置或修改本人密码，检查最近认证和原密码，撤销会话失败则回滚。 */
    @Override
    @Transactional
    public void setPassword(PasswordSetDTO request) {
        checkPassword("currentPassword", request.getCurrentPassword());
        checkPassword("newPassword", request.getNewPassword());
        SysUser user = loadCurrent();
        sessionUtils.requireRecent(sessionUtils.currentToken(), user.getUserId(), user.getPasswordHash() == null);

        // 按原来有没有密码分别检查，已有密码时不能靠漏传旧密码绕过验证。
        if (user.getPasswordHash() == null) {
            if (request.hasCurrentPassword()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CURRENT_PASSWORD_UNEXPECTED);
            }
        } else {
            verifyPassword(user, request.getCurrentPassword());
        }

        // 写入新密码哈希后撤销全部会话，Redis 失败就回滚数据库修改。
        userMapper.updatePassword(user.getUserId(), bcryptPasswordEncoder.encode(request.getNewPassword()));
        sessionUtils.revokeAll(user.getUserId());
    }

    /** 清除本人密码，必须保留可用的平台登录方式，撤销会话失败则回滚。 */
    @Override
    @Transactional
    public void clearPassword(PasswordClearDTO request) {
        checkPassword("currentPassword", request.getCurrentPassword());
        SysUser user = loadCurrent();
        sessionUtils.requireRecent(sessionUtils.currentToken(), user.getUserId(), false);
        if (user.getPasswordHash() == null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.PASSWORD_NOT_SET);
        }
        verifyPassword(user, request.getCurrentPassword());

        // 只有配置可用的平台绑定才算其他登录方式，不能清掉最后一种。
        if (!hasAvailableBinding(user.getUserId(), null)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "LAST_LOGIN_METHOD", MessageConstant.LOGIN_METHOD_REQUIRED);
        }

        // 密码要真正清成 NULL，数据库提交前再撤销全部本站会话。
        userMapper.updatePassword(user.getUserId(), null);
        sessionUtils.revokeAll(user.getUserId());
    }

    /** 获取本人当前还能用的平台绑定，不返回第三方身份标识。 */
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

    /** 解除本人平台绑定，保留至少一种可用登录方式，撤销会话失败则回滚。 */
    @Override
    @Transactional
    public void unbind(String source) {
        oauthConfiguration.requireEnabled(source);
        SysUser user = loadCurrent();
        sessionUtils.requireRecent(sessionUtils.currentToken(), user.getUserId(), false);

        List<SysUserOAuth> bindings = oauthBindingMapper.findByUser(user.getUserId());
        if (bindings.stream().noneMatch(binding -> source.equals(binding.getSource()))) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.OAUTH_BINDING_NOT_FOUND);
        }
        if (user.getPasswordHash() == null && !hasAvailableBinding(user.getUserId(), source)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "LAST_LOGIN_METHOD", MessageConstant.LOGIN_METHOD_REQUIRED);
        }

        // 用户和平台一起限制删除目标，全部会话撤销成功后才能提交。
        oauthBindingMapper.deleteBinding(user.getUserId(), source);
        sessionUtils.revokeAll(user.getUserId());
    }

    /** 只按已验证的平台身份找启用用户，未绑定时要求先完成邮箱注册，不能绕过注册校验。 */
    @Override
    @Transactional
    public long resolveOAuth(String source, String uuid) {
        // 仅按平台和已验证的身份标识查找绑定。
        SysUserOAuth existing = oauthBindingMapper.findIdentity(source, uuid);
        if (existing == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), "OAUTH_NOT_BOUND", MessageConstant.OAUTH_REGISTRATION_REQUIRED);
        }

        SysUser user = userMapper.selectById(existing.getUserId());
        enabled(user);
        SysUserOAuth current = oauthBindingMapper.findIdentity(source, uuid);
        if (current == null || !current.getUserId().equals(user.getUserId())) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.OAUTH_BINDING_CHANGED);
        }
        return user.getUserId();
    }

    /** 绑定已验证的平台身份，复核原会话，重复绑定同一身份时返回已有记录。 */
    @Override
    @Transactional
    public OAuthBindingVO bindOAuth(long userId, String tokenHash, String source, String uuid) {
        enabled(userMapper.selectById(userId));
        sessionUtils.originalToken(userId, tokenHash);

        // 同一身份重复绑定可以成功，同平台另一个身份不能覆盖已有绑定。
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

        // 数据库唯一键防止身份转移，冲突就报绑定失败并回滚。
        try {
            insertBinding(userId, source, uuid);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "OAUTH_BIND_CONFLICT", MessageConstant.OAUTH_IDENTITY_ALREADY_BOUND);
        }

        // 只返回平台和数据库生成的绑定时间，不带 uuid。
        SysUserOAuth saved = oauthBindingMapper.findByUser(userId).stream()
                .filter(binding -> source.equals(binding.getSource()))
                .findFirst()
                .orElseThrow();
        return OAuthBindingVO.builder()
                .source(source)
                .createTime(saved.getCreateTime())
                .build();
    }

    /** 检查账号状态和绑定归属，再发第三方登录会话；认证时间沿用平台验证时刻，兑换等待不能续期，提交失败就撤销新 Token。 */
    @Override
    @Transactional
    public LoginSession loginOAuth(long userId, String source, String uuid, long authenticatedAt, int timeoutSeconds) {
        SysUser user = userMapper.selectById(userId);
        enabled(user);

        // 再查原身份是否仍属于这个用户，旧票据不能恢复已经解绑的身份。
        SysUserOAuth binding = oauthBindingMapper.findIdentity(source, uuid);
        if (binding == null || !binding.getUserId().equals(userId)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), "OAUTH_STATE_INVALID", MessageConstant.OAUTH_IDENTITY_UNBOUND);
        }

        // 后台登录还要检查后台入口权限，认证时间以平台验证成功为准。
        boolean admin = timeoutSeconds == SessionUtils.ADMIN_TIMEOUT_SECONDS;
        if (admin) {
            authorizationProvider.requireScope(userId, AuthConstant.PERM_ADMIN_ACCESS);
        }
        String method = admin ? AuthConstant.LOGIN_ADMIN_OAUTH : AuthConstant.LOGIN_OAUTH;
        return createSession(user, authenticatedAt, method, timeoutSeconds);
    }

    /** 查询当前启用用户的角色、权限及数据范围。 */
    @Override
    public CapabilitiesVO currentCapabilities() {
        return authorizationProvider.capabilities(requireCurrent());
    }

    /** 查询当前用户可访问的菜单树。 */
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

    /** 后台鉴权通过后再报告目标是否存在，避免泄露账号信息。 */
    private SysUser requireUser(SysUser user) {
        if (user == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.USER_NOT_FOUND);
        }
        return user;
    }

    /** 空集合表示清空授权，无需查询候选角色。 */
    private void requireEnabledRoles(List<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return;
        }
        List<SysRole> roles = userMapper.loadRoles(roleIds);
        if (roles.size() != roleIds.size() || roles.stream().anyMatch(role -> role.getStatus() != StatusConstant.ENABLED)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ROLE_IDS);
        }
    }

    /** 替换角色后按最终授权检查管理员，再撤销全部会话。撤销失败时回滚角色变更。 */
    private void replaceRoles(SysUser user, List<Long> previous, List<Long> next) {
        // 用新角色集合替换原授权
        long userId = user.getUserId();
        userMapper.deleteRoles(List.of(userId));
        if (!next.isEmpty()) {
            userMapper.insertRoles(userId, next);
        }
        // 移除管理员角色时确保仍有可用管理员
        if (user.getStatus() == StatusConstant.ENABLED
                && previous.contains(AuthConstant.ROLE_ADMIN_ID)
                && !next.contains(AuthConstant.ROLE_ADMIN_ID)) {
            requireRemainingAdmin();
        }
        // 撤销会话并安排提交后清除授权缓存
        sessionUtils.revokeAll(userId);
        authorizationService.evictAfterCommit(userId);
    }

    /** 获取管理员保护锁后校验权限和目标用户。 */
    private Map<Long, SysUser> requireAdminTargets(List<String> items, String permission) {
        lockAdminGuard();
        adminGuard.getObject().requireScope(permission);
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

    /** 先检查权限，再确认目标用户存在。 */
    private SysUser requireAdminTarget(long userId, String permission) {
        adminGuard.getObject().requireScope(permission);
        return requireUser(userMapper.selectById(userId));
    }

    /** 检查修改后还剩多少有效管理员，调用方必须先拿到固定角色保护锁。 */
    private void requireRemainingAdmin() {
        if (userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.LAST_ADMIN, MessageConstant.LAST_ADMIN_REQUIRED);
        }
    }

    /** 只返回约定的后台用户资料，全部已分配角色都保留，包括禁用角色。 */
    private UserAdminVO adminView(SysUser user) {
        List<UserRoleVO> roles = userMapper.assignedRoles(user.getUserId());
        return adminView(user, roles);
    }

    /** 使用预加载的角色集合组装后台用户资料，避免分页列表逐行查角色。 */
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

    /** 提示邮箱未注册，仍按登录失败计数。 */
    private BusinessException unregisteredEmail() {
        return new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.EMAIL_NOT_REGISTERED);
    }

    /** 验证新邮箱后再更新绑定，邮箱不变时保留原值。 */
    private void updateVerifiedEmail(SysUser user, String email, String code) {
        // 禁止直接清空已绑定的邮箱
        String currentEmail = user.getEmail();
        if (email == null) {
            if (currentEmail != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.NEW_EMAIL_REQUIRED);
            }
            return;
        }
        // 比较规范化后的地址，跳过未变更项
        String newEmail = email.toLowerCase(Locale.ROOT);
        if (currentEmail != null && currentEmail.toLowerCase(Locale.ROOT).equals(newEmail)) {
            return;
        }
        // 验证新邮箱的验证码后再更新
        if (code == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.EMAIL_CODE_INVALID, MessageConstant.NEW_EMAIL_CODE_REQUIRED);
        }
        captchaService.verifyEmail(newEmail, emailChangePurpose(user.getUserId()), code);
        user.setEmail(newEmail);
    }

    /** 换绑验证码按操作者和目标用户隔离。 */
    private String emailChangePurpose(long userId) {
        return ICaptchaService.EMAIL_CHANGE + sessionUtils.currentUserId() + ":" + userId;
    }

    /** 在保存邮箱的事务内停用旧邮箱订阅。 */
    private void retireSubscriptionForEmailChange(SysUser user) {
        String email = user.getEmail();
        if (email != null) {
            email = email.strip().toLowerCase(Locale.ROOT);
        }
        subscriptionMapper.retireForEmailChange(user.getUserId(), email);
    }

    /** 检查当前账号状态和 Token 归属。 */
    private SysUser loadCurrent() {
        long userId = sessionUtils.currentUserId();
        SysUser user = userMapper.selectById(userId);
        enabled(user);

        sessionUtils.requireActive(sessionUtils.currentToken(), userId);
        return user;
    }

    /** 在调用方事务内写入账号，取得生成的用户 ID 后登记头像引用。 */
    private void insertUser(SysUser user) {
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            throw identityConflict(user, exception);
        }
        fileUrls.images("USER", user.getUserId(), user.getAvatar());
    }

    /** 调用方事务里创建用户并分配启用的 member，初始化角色缺了就全部回滚。 */
    private void createMember(SysUser user) {
        // 先保存用户，拿数据库自增 ID 来写角色关联。
        insertUser(user);

        // 只分配启用的 member，初始化不完整就让整个注册失败。
        if (userMapper.assignMember(user.getUserId()) != 1) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.MEMBER_ROLE_UNAVAILABLE);
        }
    }

    /** 唯一键拒绝写入后再查两个字段，合并提示；未查到账号字段冲突时保留原异常。 */
    private BusinessException identityConflict(SysUser user, DuplicateKeyException exception) {
        // 重新查询冲突字段
        List<String> fields = userMapper.findIdentityConflicts(user);
        if (fields.isEmpty()) {
            throw exception;
        }

        List<Result.FieldError> errors = new ArrayList<>();
        if (fields.contains("username")) {
            errors.add(new Result.FieldError("username", MessageConstant.USERNAME_ALREADY_USED));
        }
        if (fields.contains("email")) {
            errors.add(new Result.FieldError("email", MessageConstant.EMAIL_ALREADY_USED));
        }
        // 同时冲突时合并提示
        String message = errors.getFirst().message();
        if (errors.size() == 2) {
            message = MessageConstant.USERNAME_AND_EMAIL_ALREADY_USED;
        }
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.UNIQUE_CONFLICT, message, null, errors);
    }

    /** 调用方事务里插入平台绑定，身份及用户、平台组合都由数据库唯一键防重复。 */
    private void insertBinding(long userId, String source, String uuid) {
        SysUserOAuth binding = SysUserOAuth.builder()
                .userId(userId)
                .source(source)
                .uuid(uuid)
                .build();
        oauthBindingMapper.insert(binding);
    }

    /** 检查排除这个平台后是否还有配置可用的绑定。 */
    private boolean hasAvailableBinding(long userId, String excludingSource) {
        // 先排除待解绑平台，再看剩下的平台配置是否可用，不能只数绑定行数。
        List<SysUserOAuth> bindings = oauthBindingMapper.findByUser(userId);
        for (SysUserOAuth binding : bindings) {
            String source = binding.getSource();
            if (!source.equals(excludingSource) && oauthConfiguration.enabledSources().contains(source)) {
                return true;
            }
        }
        return false;
    }

    /** 已有密码的账号要验证当前密码，这里不改会话或认证时间。 */
    private void verifyPassword(SysUser user, String password) {
        if (password == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CURRENT_PASSWORD_REQUIRED);
        }
        if (!bcryptPasswordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED, MessageConstant.INVALID_CREDENTIALS);
        }
    }

    /** 检查用户现在是否存在且启用，不能只信登录时的状态。 */
    private void enabled(SysUser user) {
        if (user == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
        }
        if (user.getStatus() != StatusConstant.ENABLED) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.ACCOUNT_DISABLED, MessageConstant.ACCOUNT_DISABLED);
        }
    }

    /** 在同一事务里发会话并更新最近登录时间。 */
    private LoginSession createSession(SysUser user, long authenticatedAt, String method, int timeoutSeconds) {
        // 登录入口共用这里，IP 只从可信代理链取；内部非 HTTP 调用没有请求地址。
        String ip = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            ip = IpUtils.clientIp(attributes.getRequest(), authProperties.getTrustedProxies());
        }
        String location = ip == null ? null : ipLocationResolver.getIpLocation(ip);
        userMapper.updateLastLogin(user.getUserId(), ip, location);

        // 更新登录时间后的回查同时核对凭据，避免改密或换绑期间签发旧凭据的会话。
        SysUser updated = userMapper.selectById(user.getUserId());
        enabled(updated);
        if (!Objects.equals(user.getPasswordHash(), updated.getPasswordHash())
                || !Objects.equals(user.getEmail(), updated.getEmail())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.AUTH_FAILED,
                    MessageConstant.INVALID_CREDENTIALS);
        }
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

    /** 从内部用户实体里只取本人资料，不带密码哈希等敏感字段。 */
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

    /** DTO 负责必填与长度，额外检查 Unicode 字符数和 BCrypt 的 UTF-8 字节上限。 */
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
