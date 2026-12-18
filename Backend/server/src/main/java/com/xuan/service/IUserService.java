package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.AdminEmailCodeDTO;
import com.xuan.dto.AdminUserCreateDTO;
import com.xuan.dto.AdminUserQueryDTO;
import com.xuan.dto.AdminUserUpdateDTO;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.PasswordClearDTO;
import com.xuan.dto.PasswordSetDTO;
import com.xuan.dto.ProfilePatchDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.dto.UserRolesDTO;
import com.xuan.entity.SysUser;
import com.xuan.model.LoginSession;
import com.xuan.result.PageResult;
import com.xuan.session.SessionManager.MobileDevice;
import com.xuan.vo.AdminUserProfileVO;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.MeVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.OAuthBindingVO;
import com.xuan.vo.UserAdminVO;
import com.xuan.vo.UserProfileVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 用户业务接口，操作者取自当前会话。用户管理为全局操作，SELF 不缩小目标范围。
 */
public interface IUserService extends IService<SysUser> {

    /**
     * 分页查询用户，先检查后台入口和查询权限；列表和总数使用相同条件，返回全部已分配角色，不带每条记录的版本。
     *
     * @param query 已完成入口校验的分页、字面关键词和状态过滤
     * @param roleId 已校验的可空角色 ID，包含禁用角色的关联
     * @return 同过滤条件的分页统计和脱敏资料
     */
    PageResult<UserAdminVO> adminList(AdminUserQueryDTO query, Long roleId);

    /**
     * 根据 ID 查询用户详情及版本，先检查后台入口和查询权限，再在同一个只读事务中读取资料和角色；用户不存在返回 404。
     *
     * @param userId 全局目标用户 ID，不作为操作者身份
     * @return 脱敏详情及带引号版本；不存在返回 404
     */
    AdminUserProfileVO adminDetail(long userId);

    /**
     * 查询目标账号尚有效的手机会话。
     *
     * @param userId 目标用户 ID
     * @return 当前仍有效的手机设备会话
     */
    List<MobileDevice> adminMobileDevices(long userId);

    /**
     * 撤销指定手机会话，未指定会话时撤销目标账号全部会话。
     *
     * @param userId 目标用户 ID
     * @param sessionId 手机会话 ID，为空时撤销账号全部会话
     */
    void adminRevokeSessions(long userId, String sessionId);

    /**
     * 创建带密码的用户，不分配默认角色，用户名或邮箱重复时全部回滚。
     *
     * @param request 已校验的创建字段；不接受授权和审计字段
     * @return 回查数据库审计时间后的脱敏资料，不创建会话
     */
    UserAdminVO adminCreate(AdminUserCreateDTO request);

    /**
     * 根据 ID 更新用户资料，先拿保护锁和用户锁，再重新检查身份、权限和版本；状态单独批量修改。
     *
     * @param userId 目标用户 ID
     * @param request 已校验的完整资料，不含密码、用户名和角色
     * @param revision 详情整体版本，缺失、格式错误和过期分别返回 428、400、412
     * @return 更新后的资料及版本；写入失败时整笔回滚
     */
    AdminUserProfileVO adminUpdate(long userId, AdminUserUpdateDTO request, String revision);

    /**
     * 根据 ID 向目标用户要绑定的新邮箱发送验证码。
     *
     * @param userId 目标用户 ID
     * @param email 待绑定的新邮箱
     * @param request 当前 HTTP 请求
     */
    void sendAdminEmailChangeCode(long userId, String email, HttpServletRequest request);

    /**
     * 根据 ID 更新用户角色，在同一个保护锁事务中完整替换为启用的角色；保留最后一个有效管理员，提交前撤销该用户的全部会话。
     *
     * @param userId 目标用户 ID
     * @param request 已校验且不重复的角色 ID，空集合表示清空
     * @param revision 用户整体版本，角色变更与本人资料共用此版本
     * @return 新资料及版本；保护检查或 Redis 撤销失败使替换整笔回滚
     */
    AdminUserProfileVO adminAssignRoles(long userId, UserRolesDTO request, String revision);

    /**
     * 批量启用或禁用用户，先检查每个用户的版本，只修改启用状态；保留最后一个有效管理员，实际禁用时撤销会话，任一失败则整批回滚。
     *
     * @param items 待操作的用户 ID 及各自的详情版本
     * @param status 目标启用状态
     * @return 按请求顺序排列的用户 ID 和新版本
     */
    BatchVersionsVO adminSetStatusBatch(List<BatchItemDTO> items, int status);

    /**
     * 批量删除用户，先检查全部版本和内容引用，再删除用户及关联、撤销全部会话；保留最后一个有效管理员和历史记录。
     *
     * @param items 待操作的用户 ID 及各自的详情版本
     */
    void adminDeleteBatch(List<BatchItemDTO> items);

    /**
     * 注册用户并分配 member 角色，用户和角色关联一起提交，注册成功后不自动登录。
     *
     * @param request 已完成入口校验的注册资料，不含角色或状态
     * @return 数据库生成审计时间后的脱敏资料，不自动创建会话
     */
    MeVO register(RegisterDTO request);

    /**
     * 使用用户名和密码登录，先锁住用户再检查密码，按登录端指定的有效秒数生成独立 Token，并记录登录时间。
     *
     * @param request 已完成入口校验的本站登录凭据
     * @param timeoutSeconds 登录端决定的本站会话有效秒数
     * @param mobile 是否来自手机端
     * @return 独立本站会话及脱敏用户资料
     */
    LoginSession login(LoginDTO request, int timeoutSeconds, boolean mobile);

    /**
     * 注册和邮箱登录分别发送验证码，SMTP 接受后才返回成功。
     *
     * @param request 邮箱及注册或登录用途
     */
    void sendEmailCode(EmailCodeDTO request);

    /**
     * 发送后台登录验证码，先按当前邮箱锁住用户，检查启用状态和后台权限。
     *
     * @param request 后台登录邮箱
     */
    void sendAdminEmailCode(AdminEmailCodeDTO request);

    /**
     * 按当前绑定邮箱锁用户，消费对应登录端的邮件验证码，后台还检查入口权限。
     *
     * @param request 邮箱和登录验证码
     * @param timeoutSeconds 当前端的会话有效秒数
     * @param mobile 是否来自手机端
     * @return 当前端独立会话及用户资料
     */
    LoginSession loginEmail(EmailLoginDTO request, int timeoutSeconds, boolean mobile);

    /**
     * 查询当前用户资料，在用户锁内读取资料和全部角色，并一起计算版本。
     *
     * @return 脱敏资料及带引号的 X-Revision 值
     */
    UserProfileVO me();

    /**
     * 修改当前用户资料，加锁并检查版本，只更新允许修改的字段，没传的字段保持不变。
     *
     * @param request 已完成入口校验并保留字段出现性的 PATCH 请求
     * @param revision 客户端原样提交的 If-Revision，缺失时返回 428
     * @return 更新后的脱敏资料及新整体版本
     */
    UserProfileVO patch(ProfilePatchDTO request, String revision);

    /**
     * 向当前用户要绑定的新邮箱发送验证码。
     *
     * @param email 待绑定的新邮箱
     * @param request 当前 HTTP 请求
     */
    void sendEmailChangeCode(String email, HttpServletRequest request);

    /**
     * 设置或修改当前用户密码，先检查最近认证，已有密码时还要检查旧密码，提交前撤销全部会话。
     *
     * @param request 已完成入口长度校验的新密码及条件必填的当前密码
     */
    void setPassword(PasswordSetDTO request);

    /**
     * 清除当前用户密码，至少保留一种已配置且可用的第三方登录方式，提交前撤销全部会话。
     *
     * @param request 已完成入口校验的当前密码
     */
    void clearPassword(PasswordClearDTO request);

    /**
     * 查询当前启用用户的角色、权限及数据范围。
     *
     * @return 当前用户权限能力视图
     */
    CapabilitiesVO currentCapabilities();

    /**
     * 查询当前用户可访问的菜单树。
     *
     * @return 菜单树列表
     */
    List<MenuNodeVO> currentMenus();

    /**
     * 查询当前用户的第三方绑定，只返回当前可用的平台和绑定时间。
     *
     * @return 按 source 升序的绑定平台和创建时间，无可用绑定时为空列表
     */
    List<OAuthBindingVO> bindings();

    /**
     * 解除第三方绑定，在用户锁内确认仍有其他登录方式，解绑后撤销全部会话。
     *
     * @param source 待解绑的平台标识，必须在服务端启用的名单中
     */
    void unbind(String source);

    /**
     * 检查当前登录用户，供拦截器和绑定等操作使用，不能只依赖登录时的账号状态。
     *
     * @return 当前启用用户 ID
     */
    long requireCurrent();

    /** 锁内复核并撤销当前手机会话。 */
    void logoutMobile();

    /**
     * 根据第三方身份查询已绑定用户，未绑定时要求先完成邮箱注册，不自动创建账号。
     *
     * @param source 服务端确认的平台标识
     * @param uuid 已由平台验证的身份标识，原样保留
     * @param nickname 平台展示昵称，不用于创建或合并账号
     * @param avatar 平台头像，不用于创建或合并账号
     * @return 平台身份对应的启用用户 ID
     */
    long resolveOAuth(String source, String uuid, String nickname, String avatar);

    /**
     * 绑定第三方账号，在原用户锁内重新检查会话，不创建或切换其他账号。
     *
     * @param userId 发起 BIND 时从本站会话保存的用户 ID
     * @param tokenHash 发起时原 Token 的摘要，用于重新检查有效性和最近认证
     * @param source 已验证的平台标识
     * @param uuid 平台确认的原样身份标识
     * @return 绑定平台及数据库生成的创建时间
     */
    OAuthBindingVO bindOAuth(long userId, String tokenHash, String source, String uuid);

    /**
     * 使用第三方账号登录，一次性使用票据后，在用户锁内确认原身份仍已绑定，再创建会话；兑换等待不能刷新认证时间。
     *
     * @param userId 已消费 LOGIN 票据关联的用户 ID
     * @param source 票据记录的平台标识
     * @param uuid 票据记录的已验证平台身份
     * @param authenticatedAt 平台验证成功时的毫秒时间戳
     * @param timeoutSeconds 兑换端决定的本站会话有效秒数
     * @return 独立本站会话及脱敏用户资料
     */
    LoginSession loginOAuth(long userId, String source, String uuid, long authenticatedAt, int timeoutSeconds);
}
