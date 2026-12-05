package com.xuan.controller.mobile;

import com.xuan.constant.HttpConstants;
import com.xuan.result.Result;
import com.xuan.service.IUserService;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.MeVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.UserProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 手机后台的本人资料、权限、菜单与退出接口。 */
@RestController
@RequestMapping("/mobile-admin")
@RequiredArgsConstructor
public class MobileMeController {

    private final IUserService userService;

    /** 查询当前手机账号的本人资料和业务版本。 */
    @GetMapping("/me")
    public ResponseEntity<Result<MeVO>> me() {
        UserProfileVO profile = userService.me();
        return ResponseEntity.ok()
                .header(HttpConstants.HEADER_X_REVISION, profile.getRevision())
                .body(Result.ok(profile.getUser()));
    }

    /** 查询当前手机账号的有效角色、权限和数据范围。 */
    @GetMapping("/me/capabilities")
    public Result<CapabilitiesVO> capabilities() {
        return Result.ok(userService.currentCapabilities());
    }

    /** 查询当前手机账号可访问的菜单树。 */
    @GetMapping("/me/menus")
    public Result<List<MenuNodeVO>> menus() {
        return Result.ok(userService.currentMenus());
    }

    /** 退出当前手机会话，其他设备保留登录。 */
    @PostMapping("/auth/logout")
    public Result<Void> logout() {
        userService.logoutMobile();
        return Result.ok(null);
    }
}
