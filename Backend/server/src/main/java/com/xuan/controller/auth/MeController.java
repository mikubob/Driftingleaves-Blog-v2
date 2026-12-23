package com.xuan.controller.auth;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.RateLimitConstant;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.PasswordClearDTO;
import com.xuan.dto.PasswordSetDTO;
import com.xuan.dto.ProfilePatchDTO;
import com.xuan.result.Result;
import com.xuan.service.IUserService;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.MeVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.OAuthBindingVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 本人资料与安全设置前端控制器 - 提供当前登录用户个人资料与账号安全相关的 REST API 接口
 * 面向管理后台与博客前台的已登录用户，提供个人资料维护、邮箱换绑验证、密码管理、权限菜单查询及第三方绑定管理功能
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class MeController {

    private final IUserService userService;

    /**
     * 查询当前用户资料
     * 此接口用于获取当前已登录用户在管理后台或博客前台的基础资料与账号状态信息
     *
     * @return 统一响应结果，包含当前用户的个人资料视图 {@link MeVO}
     */
    @GetMapping({"/admin/me", "/blog/me"})
    public Result<MeVO> me() {
        log.info("查询当前用户资料");
        return Result.ok(userService.me());
    }

    /**
     * 修改当前用户资料
     * 此接口用于当前已登录用户按需更新昵称、头像、邮箱或个人简介等资料字段
     *
     * @param body 资料更新参数对象，包含待修改的个人资料字段及必要的邮箱验证码
     * @return 统一响应结果，包含更新后的当前用户资料视图 {@link MeVO}
     */
    @PatchMapping({"/admin/me/profile", "/blog/me/profile"})
    public Result<MeVO> patch(@Valid @RequestBody ProfilePatchDTO body) {
        log.info("修改当前用户资料");
        return Result.ok(userService.patch(body));
    }

    /**
     * 向本人的新邮箱发送绑定验证码
     * 此接口用于当前已登录用户更换或绑定邮箱前，向目标新邮箱发送一次性验证码
     *
     * @param body 新邮箱参数对象，包含待绑定的目标邮箱地址
     * @param request 当前 HTTP 请求对象，用于提取客户端信息与发送频率控制
     * @return 统一响应结果，发送成功时数据为 null
     */
    @PostMapping({"/admin/me/email-change-code", "/blog/me/email-change-code"})
    public Result<Void> emailChangeCode(@Valid @RequestBody EmailAddressDTO body, HttpServletRequest request) {
        log.info("向本人的新邮箱发送绑定验证码");
        userService.sendEmailChangeCode(body.getEmail(), request);
        return Result.ok(null);
    }

    /**
     * 设置或修改当前用户密码
     * 此接口用于当前已登录用户初次设置或修改账号密码，受按用户维度的限流策略保护
     *
     * @param body 密码设置参数对象，包含旧密码（已设密码时）与新密码
     * @return 统一响应结果，修改成功时数据为 null
     */
    @PutMapping({"/admin/me/password", "/blog/me/password"})
    @RateLimit(value = RateLimitConstant.OWN_PASSWORD, limit = RateLimitConstant.OWN_PASSWORD_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public Result<Void> password(@Valid @RequestBody PasswordSetDTO body) {
        log.info("设置或修改当前用户密码");
        userService.setPassword(body);
        return Result.ok(null);
    }

    /**
     * 清除当前用户密码
     * 此接口用于在保留其他登录方式的前提下清除当前用户密码，受按用户维度的限流策略保护
     *
     * @param body 清除密码参数对象，包含身份校验所需的当前密码等凭据
     * @return 统一响应结果，清除成功时数据为 null
     */
    @DeleteMapping({"/admin/me/password", "/blog/me/password"})
    @RateLimit(value = RateLimitConstant.OWN_PASSWORD, limit = RateLimitConstant.OWN_PASSWORD_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public Result<Void> clearPassword(@Valid @RequestBody PasswordClearDTO body) {
        log.info("清除当前用户密码");
        userService.clearPassword(body);
        return Result.ok(null);
    }

    /**
     * 查询当前用户角色、权限及数据范围
     * 此接口用于前端初始化当前登录用户的角色标识、按钮权限码与数据可见范围
     *
     * @return 统一响应结果，包含当前用户的权限能力视图 {@link CapabilitiesVO}
     */
    @GetMapping({"/admin/me/capabilities", "/blog/me/capabilities"})
    public Result<CapabilitiesVO> capabilities() {
        log.info("查询当前用户权限能力");
        return Result.ok(userService.currentCapabilities());
    }

    /**
     * 查询当前用户可访问的菜单树
     * 此接口用于管理后台获取当前登录用户拥有访问权限的导航菜单树结构
     *
     * @return 统一响应结果，包含当前用户可访问的菜单节点树列表 {@link MenuNodeVO}
     */
    @GetMapping("/admin/me/menus")
    public Result<List<MenuNodeVO>> menus() {
        log.info("查询当前用户菜单树");
        return Result.ok(userService.currentMenus());
    }

    /**
     * 查询当前用户的第三方绑定列表
     * 此接口用于展示当前登录用户已关联的所有第三方 OAuth 平台账号信息
     *
     * @return 统一响应结果，包含第三方平台绑定记录列表 {@link OAuthBindingVO}
     */
    @GetMapping({"/admin/me/oauth-bindings", "/blog/me/oauth-bindings"})
    public Result<List<OAuthBindingVO>> bindings() {
        log.info("查询当前用户第三方绑定");
        return Result.ok(userService.bindings());
    }

    /**
     * 解绑当前用户的指定第三方平台
     * 此接口用于解除当前登录用户与指定第三方 OAuth 平台的关联绑定
     *
     * @param source 待解绑的第三方平台标识（如 GITHUB 等）
     * @return 统一响应结果，解绑成功时数据为 null
     */
    @DeleteMapping({"/admin/me/oauth-bindings/{source}", "/blog/me/oauth-bindings/{source}"})
    public Result<Void> unbind(@PathVariable String source) {
        log.info("解绑当前用户第三方平台: source={}", source);
        userService.unbind(source);
        return Result.ok(null);
    }
}
