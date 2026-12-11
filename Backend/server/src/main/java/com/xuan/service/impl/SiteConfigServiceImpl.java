package com.xuan.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.constant.SiteMessages;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.FileReferences;
import com.xuan.service.ISiteConfigService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.ConfigProfileVO;
import com.xuan.vo.ConfigVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 配置行和评论创建共用锁，不加缓存，保存后下一个评论直接读取新策略。
 */
@Service
@RequiredArgsConstructor
public class SiteConfigServiceImpl extends ServiceImpl<SiteConfigMapper, BlogSiteConfig> implements ISiteConfigService {
    private static final Set<String> KEYS = Set.of(SiteConfigKeys.SITE, SiteConfigKeys.COMMENT, SiteConfigKeys.MESSAGE);
    private final SiteConfigMapper siteConfigMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;

    /**
     * SQL 同时限制 site 与公开标记，不会因为错误公开 comment 而暴露审核策略。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.CONFIGS, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public List<ConfigVO> publicConfigs() {
        return siteConfigMapper.configs(true).stream().map(this::view).toList();
    }

    /**
     * 后台只能列出三个白名单键，SELF 对这个全站资源同样有效。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ConfigVO> listConfigs() {
        requireAdmin("query");
        return siteConfigMapper.configs(false).stream().map(this::view).toList();
    }

    /**
     * 根据配置键查询站点配置及版本，先检查权限再检查配置键，资料和版本在同一个只读事务中读取。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConfigProfileVO detail(String key) {
        requireAdmin("query");
        requireKey(key);
        return profile(requireConfig(siteConfigMapper.selectById(key)));
    }

    /**
     * 先锁操作者、再锁配置；评论新增也要此行锁，开关变更不会越过正在提交的评论。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:config", permission = "blog:config:update")
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.CONFIGS, allEntries = true, condition = "#key == '" + SiteConfigKeys.SITE + "'"),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true, condition = "#key == '" + SiteConfigKeys.SITE + "'"),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true, condition = "#key == '" + SiteConfigKeys.SITE + "'")
    })
    public ConfigProfileVO update(String key, ConfigWriteDTO request, String revision) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        requireKey(key);
        BlogSiteConfig row = siteConfigMapper.lockByKey(key);
        // 等待期间权限和原 Token 可能失效，拿到配置锁后重新检查。
        requireAdmin("update");
        row = requireConfig(row);
        checkRevision(row, revision);
        Map<String, Object> value = policy(key, request.getConfigValue(), request.getIsPublic());
        row.setConfigValue(jsonMapper.writeValueAsString(value));
        row.setDescription(request.getDescription());
        row.setIsPublic(request.getIsPublic());
        siteConfigMapper.updateConfig(row);
        fileReferences.images("CONFIG", key, row.getConfigValue());
        return profile(siteConfigMapper.selectById(key));
    }

    /**
     * 检查本次配置操作权限，查询权限不能代替更新权限。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, "blog:config:" + operation);
    }

    /**
     * 不查任意数据库配置键，未知键统一404。
     */
    private void requireKey(String key) {
        if (!KEYS.contains(key)) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, SiteMessages.CONFIG_NOT_FOUND);
        }
    }

    /**
     * 初始化配置缺失不能通过 PUT 偷偷新建。
     */
    private BlogSiteConfig requireConfig(BlogSiteConfig row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, SiteMessages.CONFIG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 整理配置字段，按固定顺序生成对象，避免 MySQL 调整 JSON 属性顺序后版本无故改变。
     */
    private Map<String, Object> policy(String key, Map<String, Object> value, int isPublic) {
        // 1. 限制单条配置 JSON 总大小不超过 16 KiB。
        if (jsonMapper.writeValueAsString(value).getBytes(StandardCharsets.UTF_8).length > SiteConfigKeys.MAX_JSON_BYTES) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.CONFIG_TOO_LARGE);
        }

        // 2. 按配置键校验白名单字段与类型，并按固定顺序组装有序 Map。
        Map<String, Object> result = new LinkedHashMap<>();
        if (SiteConfigKeys.SITE.equals(key)) {
            if (!value.keySet().equals(Set.of("title", "description", "icp", "publicSecurityRecord", "startDate"))) {
                throw invalid();
            }
            result.put("title", text(SiteMessages.SITE_TITLE, value.get("title"), 1, 100));
            result.put("description", text(SiteMessages.SITE_DESCRIPTION, value.get("description"), 0, 500));
            result.put("icp", text(SiteMessages.ICP_RECORD, value.get("icp"), 0, 100));
            result.put("publicSecurityRecord", text(SiteMessages.PUBLIC_SECURITY_RECORD, value.get("publicSecurityRecord"), 0, 100));
            Object date = value.get("startDate");
            if (date != null) {
                String parsed = text(SiteMessages.SITE_START_DATE, date, 10, 10);
                try {
                    if (!parsed.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || LocalDate.parse(parsed).getYear() < 1) {
                        throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_START_DATE_FORMAT);
                    }
                } catch (DateTimeParseException exception) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_START_DATE);
                }
                date = parsed;
            }
            result.put("startDate", date);
        } else {
            if (isPublic != SiteConfigKeys.PRIVATE) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.PRIVATE_DISCUSSION_CONFIG);
            }
            if (!value.keySet().equals(Set.of(SiteConfigKeys.ENABLED, SiteConfigKeys.REVIEW_REQUIRED))) {
                throw invalid();
            }
            if (!(value.get(SiteConfigKeys.ENABLED) instanceof Boolean)
                    || !(value.get(SiteConfigKeys.REVIEW_REQUIRED) instanceof Boolean)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_DISCUSSION_SWITCH);
            }
            result.put(SiteConfigKeys.ENABLED, value.get(SiteConfigKeys.ENABLED));
            result.put(SiteConfigKeys.REVIEW_REQUIRED, value.get(SiteConfigKeys.REVIEW_REQUIRED));
        }
        return result;
    }

    /**
     * 内层文本同样按 Unicode 字符校验，不让数字或 null 冒充字符串。
     */
    private String text(String name, Object value, int min, int max) {
        if (!(value instanceof String text)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.REQUIRED_TEXT.formatted(name));
        }
        String clean = text.strip();
        int length = clean.codePointCount(0, clean.length());
        if (length < min || length > max) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.TEXT_LENGTH_RANGE.formatted(name, min, max));
        }
        return clean;
    }

    /**
     * 数据库配置损坏时明确503，不能返回空对象或默认开启；错误里不带原始配置。
     */
    private ConfigVO view(BlogSiteConfig row) {
        try {
            Map<String, Object> raw = jsonMapper.readValue(row.getConfigValue(), new TypeReference<Map<String, Object>>() { });
            if (raw == null) {
                throw invalid();
            }
            return ConfigVO.builder()
                    .configKey(row.getConfigKey())
                    .configValue(policy(row.getConfigKey(), raw, row.getIsPublic()))
                    .description(row.getDescription())
                    .isPublic(row.getIsPublic())
                    .updateTime(row.getUpdateTime())
                    .build();
        } catch (JacksonException | BusinessException exception) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, SiteMessages.SITE_CONFIG_UNAVAILABLE);
        }
    }

    /**
     * 计算配置版本，只包含已保存的业务字段，不受数据库更新时间或 JSON 属性顺序影响。
     */
    private ConfigProfileVO profile(BlogSiteConfig row) {
        ConfigVO value = view(row);
        String digest = jsonMapper.writeValueAsString(Arrays.asList(value.getConfigKey(), value.getConfigValue(),
                value.getDescription(), value.getIsPublic()));
        return ConfigProfileVO.builder()
                .config(value)
                .revision("\"" + TokenUtils.digest(digest) + "\"")
                .build();
    }

    /**
     * 权限和目标检查后再查版本，同目标更新也不能绕过旧版本。
     */
    private void checkRevision(BlogSiteConfig row, String revision) {
        RevisionUtils.check(profile(row).getRevision(), revision, SiteMessages.CONFIG_REVISION_CONFLICT);
    }

    /**
     * 配置字段错误只返回通用提示，不回显可能误填的敏感值。
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_CONFIG_ITEMS);
    }
}
