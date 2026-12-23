package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.result.Result;
import com.xuan.service.ISiteConfigService;
import com.xuan.vo.ConfigVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 站点配置管理端前端控制器 - 提供后台站点配置管理相关的 REST API 接口
 * 包含站点全量配置列表查询、按键查询配置详情及按键更新配置值等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/configs")
@RequiredArgsConstructor
public class SiteConfigController {

    private final ISiteConfigService siteConfigService;

    /**
     * 查询站点配置列表
     * 此接口用于后台系统设置页加载全部站点配置项及其当前值，需具备配置查询权限
     *
     * @return 封装后的站点配置项列表
     */
    @GetMapping
    @SaCheckPermission("blog:config:query")
    public Result<List<ConfigVO>> list() {
        log.info("查询站点配置列表");
        return Result.ok(siteConfigService.listConfigs());
    }

    /**
     * 根据配置键查询站点配置详情
     * 此接口用于后台按唯一配置键读取单个站点配置项的详细说明与当前配置值，需具备配置查询权限
     *
     * @param configKey 站点配置唯一键名
     * @return 封装后的站点配置详情对象
     */
    @GetMapping("/{configKey}")
    @SaCheckPermission("blog:config:query")
    public Result<ConfigVO> detail(@PathVariable String configKey) {
        log.info("根据配置键查询站点配置详情: configKey={}", configKey);
        return Result.ok(siteConfigService.detail(configKey));
    }

    /**
     * 根据配置键更新站点配置
     * 此接口用于后台修改指定配置键对应的站点参数值并刷新相关生效状态，需具备配置更新权限
     *
     * @param configKey 站点配置唯一键名
     * @param body 站点配置写入参数
     * @return 封装后的更新完成配置详情对象
     */
    @PutMapping("/{configKey}")
    @SaCheckPermission("blog:config:update")
    public Result<ConfigVO> update(@PathVariable String configKey,
            @Valid @RequestBody ConfigWriteDTO body) {
        log.info("更新站点配置: configKey={}", configKey);
        return Result.ok(siteConfigService.update(configKey, body));
    }
}
