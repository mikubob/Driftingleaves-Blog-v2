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
 * 本人资料与安全设置接口
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class MeController {

    private final IUserService userService;

    /**
     * 查询当前用户资料
     *
     * @return 本人资料
     */
    @GetMapping({"/admin/me", "/blog/me"})
    public Result<MeVO> me() {
        log.info("查询当前用户资料");
        return Result.ok(userService.me());
    }

    /**
     * 修改当前用户资料
     *
     * @param body 修改的资料字段
     * @return 更新后的本人资料
     */
    @PatchMapping({"/admin/me/profile", "/blog/me/profile"})
    public Result<MeVO> patch(@Valid @RequestBody ProfilePatchDTO body) {
        log.info("修改当前用户资料");
        return Result.ok(userService.patch(body));
    }

    /**
     * 向本人的新邮箱发送绑定验证码
     *
     * @param body 新邮箱参数
     * @param request 当前 HTTP 请求
     * @return 成功结果
     */
    @PostMapping({"/admin/me/email-change-code", "/blog/me/email-change-code"})
    public Result<Void> emailChangeCode(@Valid @RequestBody EmailAddressDTO body, HttpServletRequest request) {
        log.info("向本人的新邮箱发送绑定验证码");
        userService.sendEmailChangeCode(body.getEmail(), request);
        return Result.ok(null);
    }

    /**
     * 设置或修改当前用户密码
     *
     * @param body 密码设置参数
     * @return 成功结果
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
     *
     * @param body 清除密码参数
     * @return 成功结果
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
     *
     * @return 权限能力视图
     */
    @GetMapping({"/admin/me/capabilities", "/blog/me/capabilities"})
    public Result<CapabilitiesVO> capabilities() {
        log.info("查询当前用户权限能力");
        return Result.ok(userService.currentCapabilities());
    }

    /**
     * 查询当前用户可访问的菜单树
     *
     * @return 菜单树列表
     */
    @GetMapping("/admin/me/menus")
    public Result<List<MenuNodeVO>> menus() {
        log.info("查询当前用户菜单树");
        return Result.ok(userService.currentMenus());
    }

    /**
     * 查询当前用户的第三方绑定列表
     *
     * @return 第三方绑定列表
     */
    @GetMapping({"/admin/me/oauth-bindings", "/blog/me/oauth-bindings"})
    public Result<List<OAuthBindingVO>> bindings() {
        log.info("查询当前用户第三方绑定");
        return Result.ok(userService.bindings());
    }

    /**
     * 解绑当前用户的指定第三方平台
     *
     * @param source 平台标识
     * @return 成功结果
     */
    @DeleteMapping({"/admin/me/oauth-bindings/{source}", "/blog/me/oauth-bindings/{source}"})
    public Result<Void> unbind(@PathVariable String source) {
        log.info("解绑当前用户第三方平台: source={}", source);
        userService.unbind(source);
        return Result.ok(null);
    }
}
