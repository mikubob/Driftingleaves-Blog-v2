package com.xuan.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.CacheNames;
import com.xuan.constant.DataScope;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
import com.xuan.constant.SiteMessages;
import com.xuan.dto.SiteOwnerProfileWriteDTO;
import com.xuan.entity.SiteOwnerProfile;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.SiteOwnerProfileMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.UrlPolicy;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.FileReferences;
import com.xuan.service.ISiteOwnerProfileService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.SiteOwnerProfilePublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;

/**
 * 展示联系信息独立维护，不能从登录邮箱自动补全。
 */
@Service
@RequiredArgsConstructor
public class SiteOwnerProfileServiceImpl extends ServiceImpl<SiteOwnerProfileMapper, SiteOwnerProfile> implements ISiteOwnerProfileService {

    private final SiteOwnerProfileMapper siteOwnerProfileMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;

    /**
     * 查询站长公开资料。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.HOME, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public SiteOwnerProfilePublicVO publicProfile() {
        SiteOwnerProfile row = siteOwnerProfileMapper.selectById(1L);
        return row == null ? null : SiteOwnerProfilePublicVO.builder()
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
     * 查询站长资料及版本。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<SiteOwnerProfile> detail() {
        requireAdmin("query");
        return profile(siteOwnerProfileMapper.selectById(1L));
    }

    /**
     * 设置或更新站长资料。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "home:profile", permission = "site:ownerProfile:update")
    @CacheEvict(cacheNames = CacheNames.HOME, allEntries = true)
    public ResourceVersion<SiteOwnerProfile> replace(SiteOwnerProfileWriteDTO request, String revision) {
        // 1. 校验展示链接格式，并锁定管理保护检查点以串行首次初始化。
        if (!UrlPolicy.valid(request.getAvatar()) || !UrlPolicy.valid(request.getWebsite()) || !UrlPolicy.valid(
                request.getGithubUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_OWNER_DISPLAY_URL);
        }
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, SiteMessages.PROTECTION_ROLE_NOT_INITIALIZED);
        }
        requireAdmin("update");

        // 2. 锁定操作者和站长资料，等待锁后复核权限，再检查版本。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        SiteOwnerProfile row = siteOwnerProfileMapper.lockProfile();
        requireAdmin("update");
        RevisionUtils.check(profile(row).getRevision(), revision);

        // 3. 首次保存执行插入，已有记录执行完整替换，返回最新资料与版本。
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
        fileReferences.images("OWNER", 1L, row.getAvatar());
        return profile(siteOwnerProfileMapper.selectById(1L));
    }

    /**
     * 锁等待后重新检查原会话、启用身份和本次操作的ALL。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "site:ownerProfile:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 计算站长资料版本，未设置时也有版本，不包含数据库时间或账号资料。
     */
    private ResourceVersion<SiteOwnerProfile> profile(SiteOwnerProfile row) {
        Object value = row == null ? null : Arrays.asList(row.getNickname(), row.getTagline(),
                row.getDescription(), row.getAvatar(), row.getWebsite(), row.getPublicEmail(), row.getGithubUrl(),
                row.getLocation());
        return new ResourceVersion<>(row, "\"" + TokenUtils.digest(jsonMapper.writeValueAsString(value)) + "\"");
    }
}
