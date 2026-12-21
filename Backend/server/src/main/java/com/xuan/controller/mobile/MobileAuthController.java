package com.xuan.controller.mobile;

import com.xuan.result.Result;
import com.xuan.service.IUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 退出手机后台会话。
 */
@Slf4j
@RestController
@RequestMapping("/mobile-admin")
@RequiredArgsConstructor
public class MobileAuthController {

    private final IUserService userService;

    /**
     * 退出当前手机会话，其他设备保留登录
     *
     * @return 成功结果
     */
    @PostMapping("/auth/logout")
    public Result<Void> logout() {
        log.info("退出当前手机会话");
        userService.logoutMobile();
        return Result.ok(null);
    }
}
