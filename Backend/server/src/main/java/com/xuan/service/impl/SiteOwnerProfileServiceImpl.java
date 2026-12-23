package com.xuan.service.impl;

import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.SiteOwnerProfileWriteDTO;
import com.xuan.entity.SiteOwnerProfile;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.SiteOwnerProfileMapper;
import com.xuan.service.ISiteOwnerProfileService;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.SiteOwnerProfilePublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 站长资料服务实现类
 * 维护站长公开资料与头像引用，对外展示的邮箱独立于账号登录邮箱。
 */
@Service
@RequiredArgsConstructor
public class SiteOwnerProfileServiceImpl implements ISiteOwnerProfileService {

    /**
     * 站长资料数据访问层
     */
    private final SiteOwnerProfileMapper siteOwnerProfileMapper;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 文件引用解析与同步工具类
     */
    private final FileUrlUtils fileUrls;

    /**
     * 查询站长公开资料
     * 仅返回允许在首页公开展示的资料字段，并缓存非空结果。
     *
     * @return 站长公开资料视图，尚未设置时返回 null
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.HOME, key = "'profile'", unless = "#result == null")
    public SiteOwnerProfilePublicVO publicProfile() {
        // 1. 读取固定主键对应的站长资料，未初始化时直接返回 null
        SiteOwnerProfile row = siteOwnerProfileMapper.selectById(1L);
        if (row == null) {
            return null;
        }

        // 2. 组装允许前台展示的公开资料字段
        return SiteOwnerProfilePublicVO.builder()
                .nickname(row.getNickname())
                .tagline(row.getTagline())
                .description(row.getDescription())
                .avatar(row.getAvatar())
                .website(row.getWebsite())
                .publicEmail(row.getPublicEmail())
                .githubUrl(row.getGithubUrl())
                .location(row.getLocation())
                .build();
    }

    /**
     * 查询后台站长资料详情
     * 需要全站站长资料查询权限，在只读事务内读取固定主键记录。
     *
     * @return 站长资料实体，尚未设置时返回 null
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SiteOwnerProfile detail() {
        adminGuard.requireAll("site:ownerProfile:query");
        return siteOwnerProfileMapper.selectById(1L);
    }

    /**
     * 设置或完整替换站长资料
     * 在同一事务内校验链接格式、写入资料并同步头像文件引用，提交后清除首页相关缓存。
     *
     * @param request 站长资料写入参数
     * @return 保存并回查后的最新站长资料
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "home:profile", permission = "site:ownerProfile:update")
    @CacheEvict(cacheNames = CacheConstant.HOME, allEntries = true)
    public SiteOwnerProfile replace(SiteOwnerProfileWriteDTO request) {
        // 1. 校验头像、个人网站与 GitHub 主页链接的合法性
        if (!UrlUtils.valid(request.getAvatar())
                || !UrlUtils.valid(request.getWebsite())
                || !UrlUtils.valid(request.getGithubUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_OWNER_DISPLAY_URL);
        }

        // 2. 校验全站更新权限并读取当前站长资料
        adminGuard.requireAll("site:ownerProfile:update");
        SiteOwnerProfile row = siteOwnerProfileMapper.selectById(1L);

        // 3. 首次保存执行插入，已有记录则完整替换允许维护的资料字段
        boolean create = row == null;
        if (create) {
            row = new SiteOwnerProfile();
            row.setProfileId(1L);
        }
        row.setNickname(request.getNickname());
        row.setTagline(request.getTagline());
        row.setDescription(request.getDescription());
        row.setAvatar(request.getAvatar());
        row.setWebsite(request.getWebsite());
        row.setPublicEmail(request.getPublicEmail());
        row.setGithubUrl(request.getGithubUrl());
        row.setLocation(request.getLocation());
        if (create) {
            siteOwnerProfileMapper.insert(row);
        } else {
            siteOwnerProfileMapper.replace(row);
        }

        // 4. 同步头像文件引用并回查数据库最新记录
        fileUrls.images("OWNER", 1L, row.getAvatar());
        return siteOwnerProfileMapper.selectById(1L);
    }
}
