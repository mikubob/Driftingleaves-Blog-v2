package com.xuan.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.SiteOwnerProfileWriteDTO;
import com.xuan.entity.SiteOwnerProfile;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.SiteOwnerProfileMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.security.AdminGuard;
import com.xuan.service.ISiteOwnerProfileService;
import com.xuan.support.FileReferences;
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
 * 站长资料服务实现类，管理公开资料和头像引用，展示邮箱独立于登录邮箱。
 * 首次保存时通过管理保护行锁避免并发插入。
 */
@Service
@RequiredArgsConstructor
public class SiteOwnerProfileServiceImpl extends ServiceImpl<SiteOwnerProfileMapper, SiteOwnerProfile> implements ISiteOwnerProfileService {

    private final SiteOwnerProfileMapper siteOwnerProfileMapper;
    private final UserMapper userMapper;
    private final AdminGuard adminGuard;
    private final FileReferences fileReferences;

    /**
     * 查询站长公开资料。
     *
     * @return 公开资料，未设置时返回 null
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.HOME, key = "'profile'", unless = "#result == null")
    public SiteOwnerProfilePublicVO publicProfile() {
        SiteOwnerProfile row = siteOwnerProfileMapper.selectById(1L);
        if (row == null) {
            return null;
        }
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
     * 查询站长资料。
     *
     * @return 站长资料详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SiteOwnerProfile detail() {
        adminGuard.requireAll("site:ownerProfile:query");
        return siteOwnerProfileMapper.selectById(1L);
    }

    /**
     * 设置或更新站长资料。
     *
     * @param request 站长资料写入参数
     * @return 保存后的站长资料
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "home:profile", permission = "site:ownerProfile:update")
    @CacheEvict(cacheNames = CacheConstant.HOME, allEntries = true)
    public SiteOwnerProfile replace(SiteOwnerProfileWriteDTO request) {
        // 1. 校验展示链接，再锁住管理保护行，避免并发创建站长资料。
        if (!UrlUtils.valid(request.getAvatar())
                || !UrlUtils.valid(request.getWebsite())
                || !UrlUtils.valid(request.getGithubUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_OWNER_DISPLAY_URL);
        }
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.PROTECTION_ROLE_NOT_INITIALIZED);
        }
        adminGuard.requireAll("site:ownerProfile:update");

        // 2. 锁定操作者和站长资料，等待锁后复核权限。
        adminGuard.lockActorAndRequireAll("site:ownerProfile:update");
        SiteOwnerProfile row = siteOwnerProfileMapper.lockProfile();
        adminGuard.requireAll("site:ownerProfile:update");

        // 3. 首次保存执行插入，已有记录执行完整替换。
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

        // 4. 同步头像引用，回查最新资料。
        fileReferences.images("OWNER", 1L, row.getAvatar());
        return siteOwnerProfileMapper.selectById(1L);
    }
}
