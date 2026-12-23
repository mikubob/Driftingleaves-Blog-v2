package com.xuan.service;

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
import com.xuan.result.PageResult;
import com.xuan.utils.SessionUtils.LoginSession;
import com.xuan.utils.SessionUtils.MobileDevice;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.MeVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.OAuthBindingVO;
import com.xuan.vo.UserAdminVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 用户服务接口 - 定义后台全局用户管理、本人账号安全及第三方绑定相关的业务操作方法
 * 涵盖用户增删改查、角色授权与会话吊销、账密及邮箱认证、个人资料维护与 OAuth 绑定，操作者身份统一取自当前会话
 */
public interface IUserService {

    /**
     * 分页查询后台用户列表
     * 校验后台入口及用户查询权限后按相同条件统计列表与总数，返回全部已分配角色（含禁用角色）
     *
     * @param query 已完成入口校验的分页、字面关键词及状态筛选条件
     * @param roleId 可选的角色 ID 筛选条件，包含禁用角色关联
     * @return 后台用户视图分页结果
     */
    PageResult<UserAdminVO> adminList(AdminUserQueryDTO query, Long roleId);

    /**
     * 根据用户 ID 查询后台用户完整详情
     * 校验后台入口及用户查询权限并在同一只读事务中读取用户资料与角色集合，不存在时返回 404
     *
     * @param userId 全局目标用户 ID（不作为当前操作者身份）
     * @return 后台用户详情视图
     */
    UserAdminVO adminDetail(long userId);

    /**
     * 查询目标账号当前仍有效的手机端登录设备列表
     * 校验后台权限后汇总目标用户在 Redis 中的活跃手机后台会话记录
     *
     * @param userId 目标用户 ID
     * @return 目标账号尚有效的手机会话设备列表
     */
    List<MobileDevice> adminMobileDevices(long userId);

    /**
     * 撤销目标用户的指定手机会话或全部端会话
     * 传入 sessionId 时仅吊销对应手机会话，留空时强制撤销目标账号在所有端的全部有效会话
     *
     * @param userId 目标用户 ID
     * @param sessionId 待撤销的手机会话 ID，为空时撤销该账号全部会话
     */
    void adminRevokeSessions(long userId, String sessionId);

    /**
     * 在后台创建带初始密码的新用户账号
     * 创建时不自动分配默认角色，遇到用户名或邮箱唯一键冲突时整体回滚
     *
     * @param request 已完成校验的后台用户创建参数（不含授权及审计字段）
     * @return 创建成功后的后台用户详情视图
     */
    UserAdminVO adminCreate(AdminUserCreateDTO request);

    /**
     * 根据用户 ID 更新后台用户基本资料
     * 复核操作者身份与权限后替换允许修改的资料字段，账号启用状态须通过批量接口单独调整
     *
     * @param userId 目标用户 ID
     * @param request 已完成校验的资料更新参数（不含密码、用户名和角色）
     * @return 更新后的后台用户详情视图
     */
    UserAdminVO adminUpdate(long userId, AdminUserUpdateDTO request);

    /**
     * 向管理员为目标用户指定的新邮箱发送绑定验证码
     * 校验管理权限、请求限流与邮箱可用性后通过邮件投递换绑验证码
     *
     * @param userId 目标用户 ID
     * @param email 待绑定的新邮箱地址
     * @param request 当前 HTTP 请求对象
     */
    void sendAdminEmailChangeCode(long userId, String email, HttpServletRequest request);

    /**
     * 整体替换目标用户的角色分配集合
     * 在保护锁事务中替换为启用状态的角色并兜底保留最后一名有效管理员，提交前撤销该用户全部会话
     *
     * @param userId 目标用户 ID
     * @param request 已校验且去重的角色 ID 集合，空集合表示清空角色
     * @return 角色变更后的后台用户详情视图
     */
    UserAdminVO adminAssignRoles(long userId, UserRolesDTO request);

    /**
     * 批量启用或禁用后台用户账号
     * 校验全部目标并兜底保留最后一名有效管理员，发生实际禁用时同步撤销会话，任一失败则整批回滚
     *
     * @param items 待变更状态的用户 ID 字符串列表
     * @param status 目标启用状态值
     */
    void adminSetStatusBatch(List<String> items, int status);

    /**
     * 批量删除后台用户账号
     * 校验全部目标、内容引用与最后一名有效管理员兜底约束，删除账号及关联并撤销全部会话，保留历史记录
     *
     * @param items 待删除的用户 ID 字符串列表
     */
    void adminDeleteBatch(List<String> items);

    /**
     * 执行新用户注册并授予默认 member 角色
     * 在同一事务中持久化用户资料与默认角色关联，注册完成后不自动签发登录会话
     *
     * @param request 已完成入口校验的注册参数（不含角色和状态）
     * @return 包含数据库生成审计时间的脱敏用户资料视图
     */
    MeVO register(RegisterDTO request);

    /**
     * 使用用户名和密码执行登录认证
     * 校验账号状态与密码哈希后按登录端指定有效期签发独立 Token，并刷新最近登录时间
     *
     * @param request 已完成入口校验的本站账密登录凭据
     * @param timeoutSeconds 登录端指定的本站会话有效秒数
     * @param mobile 是否为手机后台端发起的登录请求
     * @return 独立登录会话及脱敏用户资料
     */
    LoginSession login(LoginDTO request, int timeoutSeconds, boolean mobile);

    /**
     * 发送博客端注册或登录用途的邮件验证码
     * 校验邮箱业务规则后投递邮件验证码，仅在 SMTP 服务器受理投递后返回成功
     *
     * @param request 邮箱地址及业务用途（注册或登录）参数
     */
    void sendEmailCode(EmailCodeDTO request);

    /**
     * 发送后台登录用途的邮件验证码
     * 按当前绑定邮箱检索用户并校验账号启用状态与后台入口权限，通过后投递验证码
     *
     * @param request 后台登录邮箱参数
     */
    void sendAdminEmailCode(EmailAddressDTO request);

    /**
     * 使用绑定邮箱及邮件验证码执行登录认证
     * 按当前绑定邮箱匹配用户并一次性消费对应端的邮件验证码，后台端额外校验后台入口权限
     *
     * @param request 邮箱地址与登录验证码参数
     * @param timeoutSeconds 当前登录端的会话有效秒数
     * @param mobile 是否为手机后台端发起的登录请求
     * @return 当前端独立登录会话及脱敏用户资料
     */
    LoginSession loginEmail(EmailLoginDTO request, int timeoutSeconds, boolean mobile);

    /**
     * 查询当前登录用户的个人脱敏资料
     * 在同一只读快照事务中读取本人资料及全部关联角色，确保视图一致性
     *
     * @return 当前用户的脱敏个人资料视图
     */
    MeVO me();

    /**
     * 局部更新当前登录用户的个人资料
     * 仅更新请求中明确出现的允许修改字段，未传入字段保持原值不变
     *
     * @param request 已完成入口校验并保留字段出现语义的 PATCH 更新参数
     * @return 更新后的当前用户脱敏资料视图
     */
    MeVO patch(ProfilePatchDTO request);

    /**
     * 向当前登录用户待绑定的新邮箱发送验证码
     * 校验最近认证、请求限流与目标邮箱可用性后投递换绑验证码邮件
     *
     * @param email 待绑定的新邮箱地址
     * @param request 当前 HTTP 请求对象
     */
    void sendEmailChangeCode(String email, HttpServletRequest request);

    /**
     * 设置或修改当前登录用户的登录密码
     * 校验最近认证状态并在已有密码时核对当前旧密码，事务提交前撤销当前用户全部会话
     *
     * @param request 已完成长度校验的新密码及条件必填的旧密码参数
     */
    void setPassword(PasswordSetDTO request);

    /**
     * 清除当前登录用户的本地登录密码
     * 要求账号至少保留一种已配置且可用的第三方登录方式，校验当前密码后撤销全部会话
     *
     * @param request 已完成入口校验的当前密码参数
     */
    void clearPassword(PasswordClearDTO request);

    /**
     * 查询当前启用用户的角色、接口权限及数据范围能力集合
     * 聚合当前用户所有有效角色的权限并计算最终生效的数据访问范围
     *
     * @return 当前用户的权限能力汇总视图
     */
    CapabilitiesVO currentCapabilities();

    /**
     * 查询当前登录用户可访问的后台菜单树
     * 根据当前用户有效角色授权过滤并组装有序菜单节点树
     *
     * @return 当前用户可见的菜单节点树列表
     */
    List<MenuNodeVO> currentMenus();

    /**
     * 查询当前登录用户已绑定的第三方平台列表
     * 仅返回服务端当前启用平台的绑定记录及绑定时间，按平台标识升序排列
     *
     * @return 按 source 升序排列的第三方绑定视图列表，无可用绑定时返回空列表
     */
    List<OAuthBindingVO> bindings();

    /**
     * 解除当前登录用户指定平台的第三方账号绑定
     * 确认解绑后账号仍保留本地密码或其他可用登录方式，解绑完成后撤销全部登录会话
     *
     * @param source 待解绑的第三方平台标识（须位于服务端启用名单内）
     */
    void unbind(String source);

    /**
     * 实时校验并返回当前登录且处于启用状态的用户 ID
     * 供拦截器、授权及敏感业务入口复核数据库实时账号状态，避免仅依赖登录时快照
     *
     * @return 当前处于启用状态的用户 ID
     */
    long requireCurrent();

    /**
     * 复核并撤销当前请求的手机后台登录会话
     * 仅注销本次请求携带的手机端独立会话，不影响其他设备或网页端会话
     */
    void logoutMobile();

    /**
     * 根据第三方平台身份解析已绑定的本站启用用户 ID
     * 仅查找现有绑定关系且不自动注册新账号，未绑定时提示用户先完成邮箱注册
     *
     * @param source 服务端确认的第三方平台标识
     * @param uuid 第三方平台核验后的原始用户唯一标识
     * @return 对应已绑定且处于启用状态的本站用户 ID
     */
    long resolveOAuth(String source, String uuid);

    /**
     * 将已验证的第三方平台身份绑定至指定本站账号
     * 复核发起时的原 Token 摘要、会话活性与最近认证时间，绝不自动创建或切换其他账号
     *
     * @param userId 发起 BIND 流程时从本站会话保存的用户 ID
     * @param tokenHash 发起绑定时原会话 Token 的摘要，用于复核会话有效性与最近认证
     * @param source 已验证的第三方平台标识
     * @param uuid 第三方平台确认的原始用户唯一标识
     * @return 绑定成功后的平台标识与绑定时间视图
     */
    OAuthBindingVO bindOAuth(long userId, String tokenHash, String source, String uuid);

    /**
     * 使用已核验的第三方账号身份签发本站登录会话
     * 一次性消费登录票据后再次确认绑定关系及账号状态，沿用平台认证时间戳而不因兑换等待刷新认证时间
     *
     * @param userId 已消费 LOGIN 票据关联的本站用户 ID
     * @param source 票据记录的第三方平台标识
     * @param uuid 票据记录的已验证第三方身份标识
     * @param authenticatedAt 第三方平台认证成功时的毫秒时间戳
     * @param timeoutSeconds 兑换端决定的本站会话有效秒数
     * @return 独立本站登录会话及脱敏用户资料
     */
    LoginSession loginOAuth(long userId, String source, String uuid, long authenticatedAt, int timeoutSeconds);
}
