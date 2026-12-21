package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.SiteOwnerProfileWriteDTO;
import com.xuan.result.Result;
import com.xuan.service.ISiteOwnerProfileService;
import com.xuan.vo.SiteOwnerProfileAdminVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端站长资料接口
 */
@Slf4j
@RestController("adminSiteOwnerProfileController")
@RequestMapping("/admin/home/profile")
@RequiredArgsConstructor
public class SiteOwnerProfileController {

    private final ISiteOwnerProfileService siteOwnerProfileService;

    /**
     * 查询站长资料
     *
     * @return 主人资料
     */
    @GetMapping
    @SaCheckPermission("site:ownerProfile:query")
    public Result<SiteOwnerProfileAdminVO> detail() {
        log.info("查询站长资料");
        return Result.ok(SiteOwnerProfileAdminVO.from(siteOwnerProfileService.detail()));
    }

    /**
     * 设置或更新站长资料
     *
     * @param request 主人资料写入参数
     * @return 更新后的主人资料
     */
    @PutMapping
    @SaCheckPermission("site:ownerProfile:update")
    public Result<SiteOwnerProfileAdminVO> replace(@Valid @RequestBody SiteOwnerProfileWriteDTO request) {
        log.info("更新站长资料");
        return Result.ok(SiteOwnerProfileAdminVO.from(siteOwnerProfileService.replace(request)));
    }
}
