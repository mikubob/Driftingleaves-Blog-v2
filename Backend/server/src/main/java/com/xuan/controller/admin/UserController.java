package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.AdminUserCreateDTO;
import com.xuan.dto.AdminUserQueryDTO;
import com.xuan.dto.AdminUserUpdateDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.UserRolesDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IUserService;
import com.xuan.utils.IdUtils;
import com.xuan.utils.SessionUtils.MobileDevice;
import com.xuan.vo.UserAdminVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * 用户管理端前端控制器 - 提供后台用户管理相关的 REST API 接口
 * 包含用户分页查询、详情获取、移动端与全端会话管理、换绑邮箱验证码发送、新增、编辑、角色分配及批量启停与删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/users")
@RequiredArgsConstructor
public class UserController {

    private final IUserService userService;

    /**
     * 分页查询后台用户列表
     * 此接口用于后台按关键词、状态及角色 ID 等条件分页筛选系统账号，需具备用户查询权限
     *
     * @param query 后台用户分页及条件查询参数
     * @return 封装后的后台用户分页结果
     */
    @GetMapping
    @SaCheckPermission("sys:user:query")
    public Result<PageResult<UserAdminVO>> list(@Valid @ModelAttribute AdminUserQueryDTO query) {
        log.info("分页查询用户列表");
        // 1. 解析可选的角色筛选主键 ID
        Long roleId = IdUtils.parse(query.getRoleId());
        // 2. 执行分页查询并返回用户列表
        return Result.ok(userService.adminList(query, roleId));
    }

    /**
     * 根据 ID 查询用户详情
     * 此接口用于后台获取指定系统账号的完整资料、状态与绑定角色信息，需具备用户查询权限
     *
     * @param userId 用户主键 ID 字符串
     * @return 封装后的后台用户详情对象
     */
    @GetMapping("/{userId}")
    @SaCheckPermission("sys:user:query")
    public Result<UserAdminVO> detail(@PathVariable String userId) {
        log.info("根据 ID 查询用户详情: userId={}", userId);
        return Result.ok(userService.adminDetail(IdUtils.parse(userId)));
    }

    /**
     * 查询目标账号的有效手机会话
     * 此接口用于管理员排查或管理指定用户当前活跃的移动端登录设备会话列表，需具备用户更新权限
     *
     * @param userId 目标用户主键 ID 字符串
     * @return 封装后的有效移动端登录设备会话列表
     */
    @GetMapping("/{userId}/mobile-sessions")
    @SaCheckPermission("sys:user:update")
    public Result<List<MobileDevice>> mobileSessions(@PathVariable String userId) {
        log.info("查询目标账号的有效手机会话");
        return Result.ok(userService.adminMobileDevices(IdUtils.parse(userId)));
    }

    /**
     * 撤销目标账号的指定手机会话
     * 此接口用于管理员强制下线指定用户的单个移动端登录会话，需具备用户更新权限
     *
     * @param userId 目标用户主键 ID 字符串
     * @param sessionId 64 位小写十六进制手机会话标识
     * @return 统一成功响应，data 字段为空
     */
    @DeleteMapping("/{userId}/mobile-sessions/{sessionId}")
    @SaCheckPermission("sys:user:update")
    public Result<Void> revokeMobileSession(@PathVariable String userId,
            @PathVariable @Pattern(regexp = "[a-f0-9]{64}") String sessionId) {
        log.info("撤销目标账号的指定手机会话");
        userService.adminRevokeSessions(IdUtils.parse(userId), sessionId);
        return Result.ok(null);
    }

    /**
     * 撤销目标账号在各端的全部会话
     * 此接口用于管理员一键强制踢出指定用户在 Web 端与移动端的全部在线会话，需具备用户更新权限
     *
     * @param userId 目标用户主键 ID 字符串
     * @return 统一成功响应，data 字段为空
     */
    @DeleteMapping("/{userId}/sessions")
    @SaCheckPermission("sys:user:update")
    public Result<Void> revokeSessions(@PathVariable String userId) {
        log.info("撤销目标账号在各端的全部会话");
        userService.adminRevokeSessions(IdUtils.parse(userId), null);
        return Result.ok(null);
    }

    /**
     * 向目标用户的新邮箱发送绑定验证码
     * 此接口用于管理员协助指定账号更换绑定邮箱时，向目标新邮箱下发校验验证码，需具备用户更新权限
     *
     * @param userId 目标用户主键 ID 字符串
     * @param body 新邮箱地址参数
     * @param request 当前 HTTP 请求对象，用于提取客户端环境与限流上下文
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/{userId}/email-change-code")
    @SaCheckPermission("sys:user:update")
    public Result<Void> emailChangeCode(@PathVariable String userId,
            @Valid @RequestBody EmailAddressDTO body, HttpServletRequest request) {
        log.info("向目标用户的新邮箱发送绑定验证码");
        userService.sendAdminEmailChangeCode(IdUtils.parse(userId), body.getEmail(), request);
        return Result.ok(null);
    }

    /**
     * 创建后台用户
     * 此接口用于管理员新增系统用户账号，创建成功后返回 201 状态码及新资源 Location 响应头，需具备用户创建权限
     *
     * @param body 用户创建参数（包含用户名、密码、邮箱、角色等信息）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建用户详情
     */
    @PostMapping
    @SaCheckPermission("sys:user:create")
    public ResponseEntity<Result<UserAdminVO>> create(@Valid @RequestBody AdminUserCreateDTO body) {
        log.info("创建用户");
        // 1. 创建后台用户账号记录
        UserAdminVO user = userService.adminCreate(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/users/" + user.getUserId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(user));
    }

    /**
     * 根据 ID 更新用户资料
     * 此接口用于管理员修改指定账号的昵称、邮箱、密码或状态等基础信息，需具备用户更新权限
     *
     * @param userId 用户主键 ID 字符串
     * @param body 用户资料更新参数
     * @return 封装后的更新完成用户详情对象
     */
    @PutMapping("/{userId}")
    @SaCheckPermission("sys:user:update")
    public Result<UserAdminVO> update(@PathVariable String userId,
            @Valid @RequestBody AdminUserUpdateDTO body) {
        log.info("更新用户资料: userId={}", userId);
        return Result.ok(userService.adminUpdate(IdUtils.parse(userId), body));
    }

    /**
     * 根据 ID 更新用户角色
     * 此接口用于管理员为指定账号全量重新分配系统角色集合，需具备用户角色分配权限
     *
     * @param userId 用户主键 ID 字符串
     * @param body 角色分配参数（包含目标角色 ID 列表）
     * @return 封装后的角色更新完成用户详情对象
     */
    @PutMapping("/{userId}/roles")
    @SaCheckPermission("sys:user:assignRole")
    public Result<UserAdminVO> roles(@PathVariable String userId,
            @Valid @RequestBody UserRolesDTO body) {
        log.info("分配用户角色: userId={}", userId);
        return Result.ok(userService.adminAssignRoles(IdUtils.parse(userId), body));
    }

    /**
     * 批量启用用户
     * 此接口用于管理员批量将指定系统账号状态置为启用（状态值 1），需具备用户更新权限
     *
     * @param body 批量操作参数（包含待启用的用户 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-enable")
    @SaCheckPermission("sys:user:update")
    public Result<Void> enable(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量启用用户: count={}", body.getIds().size());
        userService.adminSetStatusBatch(body.getIds(), 1);
        return Result.ok(null);
    }

    /**
     * 批量禁用用户
     * 此接口用于管理员批量将指定系统账号状态置为禁用（状态值 0），需具备用户更新权限
     *
     * @param body 批量操作参数（包含待禁用的用户 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-disable")
    @SaCheckPermission("sys:user:update")
    public Result<Void> disable(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量禁用用户: count={}", body.getIds().size());
        userService.adminSetStatusBatch(body.getIds(), 0);
        return Result.ok(null);
    }

    /**
     * 批量删除用户
     * 此接口用于管理员批量删除指定的系统用户账号，需具备用户删除权限
     *
     * @param body 批量操作参数（包含待删除的用户 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("sys:user:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除用户: count={}", body.getIds().size());
        userService.adminDeleteBatch(body.getIds());
        return Result.ok(null);
    }
}
