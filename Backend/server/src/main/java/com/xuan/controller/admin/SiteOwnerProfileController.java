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
 * 站长资料管理端前端控制器 - 提供后台站长资料管理相关的 REST API 接口
 * 包含站长个人档案详情获取及整体覆盖更新等功能
 */
@Slf4j
@RestController("adminSiteOwnerProfileController")
@RequestMapping("/admin/home/profile")
@RequiredArgsConstructor
public class SiteOwnerProfileController {

    private final ISiteOwnerProfileService siteOwnerProfileService;

    /**
     * 查询站长资料详情
     * 此接口用于后台首页档案编辑页加载当前站长的公开资料、头像与简介信息，需具备站长资料查询权限
     *
     * @return 封装后的后台站长资料详情对象
     */
    @GetMapping
    @SaCheckPermission("site:ownerProfile:query")
    public Result<SiteOwnerProfileAdminVO> detail() {
        log.info("查询站长资料");
        return Result.ok(SiteOwnerProfileAdminVO.from(siteOwnerProfileService.detail()));
    }

    /**
     * 设置或更新站长资料
     * 此接口用于后台保存并整体替换站长个人资料配置，需具备站长资料更新权限
     *
     * @param request 站长资料写入参数
     * @return 封装后的更新完成站长资料详情对象
     */
    @PutMapping
    @SaCheckPermission("site:ownerProfile:update")
    public Result<SiteOwnerProfileAdminVO> replace(@Valid @RequestBody SiteOwnerProfileWriteDTO request) {
        log.info("更新站长资料");
        return Result.ok(SiteOwnerProfileAdminVO.from(siteOwnerProfileService.replace(request)));
    }
}
