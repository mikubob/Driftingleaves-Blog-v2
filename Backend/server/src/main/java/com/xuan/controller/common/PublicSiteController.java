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
 * 博客、简历和主页共用的站点信息接口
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
     *
     * @return 公开配置列表
     */
    @GetMapping({"/blog/configs", "/cv/configs", "/home/configs"})
    public Result<List<ConfigVO>> configs() {
        log.info("查询公开站点配置");
        return Result.ok(siteConfigService.publicConfigs());
    }

    /**
     * 查询站长公开资料
     *
     * @return 站长公开资料
     */
    @GetMapping({"/blog/profile", "/cv/profile", "/home/profile"})
    public Result<SiteOwnerProfilePublicVO> profile() {
        log.info("查询站长公开资料");
        return Result.ok(siteOwnerProfileService.publicProfile());
    }

    /**
     * 查询公开社交链接列表
     *
     * @return 社交链接列表
     */
    @GetMapping({"/blog/social-links", "/cv/social-links", "/home/social-links"})
    public Result<List<SocialPublicVO>> socialLinks() {
        log.info("查询公开社交链接列表");
        return Result.ok(socialService.publicItems());
    }
}
