package com.xuan.controller.common;

import com.xuan.result.Result;
import com.xuan.service.ISiteConfigService;
import com.xuan.service.ISiteOwnerProfileService;
import com.xuan.service.ISocialService;
import com.xuan.vo.ConfigVO;
import com.xuan.vo.SiteOwnerProfilePublicVO;
import com.xuan.vo.SocialPublicVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 公共站点信息前端控制器 - 提供多站点公开配置、站长资料与社交链接相关的 REST API 接口
 * 面向博客前台、简历页与个人主页，统一提供无需登录即可访问的站点基础展示信息
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class PublicSiteController {

    private final ISiteConfigService siteConfigService;
    private final ISiteOwnerProfileService siteOwnerProfileService;
    private final ISocialService socialService;

    /**
     * 查询公开站点配置列表
     * 此接口用于博客前台与个人主页获取可公开展示的站点配置项集合
     *
     * @return 统一响应结果，包含公开站点配置列表 {@link ConfigVO}
     */
    @GetMapping({"/blog/configs", "/home/configs"})
    public Result<List<ConfigVO>> configs() {
        log.info("查询公开站点配置");
        return Result.ok(siteConfigService.publicConfigs());
    }

    /**
     * 查询站长公开资料
     * 此接口用于博客前台、简历页与个人主页获取站长对外展示的个人资料信息
     *
     * @return 统一响应结果，包含站长公开资料视图 {@link SiteOwnerProfilePublicVO}
     */
    @GetMapping({"/blog/profile", "/cv/profile", "/home/profile"})
    public Result<SiteOwnerProfilePublicVO> profile() {
        log.info("查询站长公开资料");
        return Result.ok(siteOwnerProfileService.publicProfile());
    }

    /**
     * 查询公开社交链接列表
     * 此接口用于博客前台、简历页与个人主页获取启用中的站长社交媒体链接列表
     *
     * @return 统一响应结果，包含公开社交链接列表 {@link SocialPublicVO}
     */
    @GetMapping({"/blog/social-links", "/cv/social-links", "/home/social-links"})
    public Result<List<SocialPublicVO>> socialLinks() {
        log.info("查询公开社交链接列表");
        return Result.ok(socialService.publicItems());
    }
}
