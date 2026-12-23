package com.xuan.controller.mobile;

import com.xuan.result.Result;
import com.xuan.service.IUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 手机端认证前端控制器 - 提供移动端会话注销相关的 REST API 接口
 * 面向手机管理端已登录账号，提供退出当前移动端登录会话并保留其他设备登录状态的能力
 */
@Slf4j
@RestController
@RequestMapping("/mobile-admin")
@RequiredArgsConstructor
public class MobileAuthController {

    private final IUserService userService;

    /**
     * 退出当前手机会话
     * 此接口用于注销当前手机管理端的访问令牌会话，不影响同一账号在其他设备上的登录状态
     *
     * @return 统一响应结果，注销成功时数据为 null
     */
    @PostMapping("/auth/logout")
    public Result<Void> logout() {
        log.info("退出当前手机会话");
        userService.logoutMobile();
        return Result.ok(null);
    }
}
