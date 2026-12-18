package com.xuan.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.constant.SiteMessages;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.security.AdminGuard;
import com.xuan.service.ISiteConfigService;
import com.xuan.store.FileReferences;
import com.xuan.utils.RevisionUtils;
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
 * 站点配置服务实现类，管理站点信息、评论和留言开关。
 * 后台按配置权限访问全站设置，SELF 也可操作。修改评论策略时与新增评论共用配置行锁。
 */
@Service
@RequiredArgsConstructor
public class SiteConfigServiceImpl extends ServiceImpl<SiteConfigMapper, BlogSiteConfig> implements ISiteConfigService {

    private static final Set<String> KEYS = Set.of(SiteConfigKeys.SITE, SiteConfigKeys.COMMENT, SiteConfigKeys.MESSAGE);

    private final SiteConfigMapper siteConfigMapper;
    private final AdminGuard adminGuard;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;

    /**
     * 只返回标记为公开的站点信息，防止泄露审核策略。
     *
     * @return 允许公开的站点配置
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.CONFIGS, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public List<ConfigVO> publicConfigs() {
        return siteConfigMapper.configs(true).stream().map(this::view).toList();
    }

    /**
     * 查询白名单内的三类配置，具有查询权限的账号均可查看。
     *
     * @return 白名单内的站点配置
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ConfigVO> listConfigs() {
        adminGuard.requireScope("blog:config:query");
        return siteConfigMapper.configs(false).stream().map(this::view).toList();
    }

    /**
     * 根据配置键查询站点配置及版本，先检查权限再检查配置键，资料和版本在同一个只读事务中读取。
     *
     * @param key 配置键
     * @return 站点配置详情及当前版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConfigProfileVO detail(String key) {
        adminGuard.requireScope("blog:config:query");
        requireKey(key);
        BlogSiteConfig row = requireConfig(siteConfigMapper.selectById(key));
        return profile(row);
    }

    /**
     * 更新指定配置，版本校验、配置写入和图片引用同步在同一事务内完成。
     *
     * @param key 配置键
     * @param request 站点配置写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的站点配置及版本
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
        // 1. 锁住操作者，检查更新权限和配置键。
        adminGuard.lockActorAndRequireScope("blog:config:update");
        requireKey(key);

        // 2. 等待配置锁期间会话或权限可能失效，拿到锁后重新检查，再核对版本。
        BlogSiteConfig row = siteConfigMapper.lockByKey(key);
        adminGuard.requireScope("blog:config:update");
        requireConfig(row);
        checkRevision(row, revision);

        // 3. 按配置类型校验字段和公开范围，再保存配置。
        Map<String, Object> value = policy(key, request.getConfigValue(), request.getIsPublic());
        row.setConfigValue(jsonMapper.writeValueAsString(value));
        row.setDescription(request.getDescription());
        row.setIsPublic(request.getIsPublic());
        siteConfigMapper.updateConfig(row);

        // 4. 同步图片引用，再回查配置和版本。
        fileReferences.images("CONFIG", key, row.getConfigValue());
        BlogSiteConfig saved = siteConfigMapper.selectById(key);
        return profile(saved);
    }

    /**
     * 检查配置键是否在白名单内，未知键返回 404。
     *
     * @param key 配置键
     */
    private void requireKey(String key) {
        if (!KEYS.contains(key)) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                    SiteMessages.CONFIG_NOT_FOUND);
        }
    }

    /**
     * 要求配置已存在，更新时不补建缺失的配置。
     *
     * @param row 站点配置记录
     * @return 已确认存在的站点配置记录
     */
    private BlogSiteConfig requireConfig(BlogSiteConfig row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                    SiteMessages.CONFIG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 整理配置字段，按固定顺序生成对象，避免 MySQL 调整 JSON 属性顺序后版本无故改变。
     *
     * @param key 配置键
     * @param value 待校验的配置对象
     * @param isPublic 是否公开
     * @return 按固定顺序整理的配置项
     */
    private Map<String, Object> policy(String key, Map<String, Object> value, int isPublic) {
        // 1. 限制单条配置 JSON 总大小不超过 16 KiB。
        String json = jsonMapper.writeValueAsString(value);
        if (json.getBytes(StandardCharsets.UTF_8).length > SiteConfigKeys.MAX_JSON_BYTES) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.CONFIG_TOO_LARGE);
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

            result.put("startDate", startDate(value.get("startDate")));
            return result;
        }

        // 3. 评论和留言配置只允许保存两个布尔开关，且必须为私有。
        if (isPublic != SiteConfigKeys.PRIVATE) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.PRIVATE_DISCUSSION_CONFIG);
        }
        if (!value.keySet().equals(Set.of(SiteConfigKeys.ENABLED, SiteConfigKeys.REVIEW_REQUIRED))) {
            throw invalid();
        }
        if (!(value.get(SiteConfigKeys.ENABLED) instanceof Boolean)
                || !(value.get(SiteConfigKeys.REVIEW_REQUIRED) instanceof Boolean)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.INVALID_DISCUSSION_SWITCH);
        }
        result.put(SiteConfigKeys.ENABLED, value.get(SiteConfigKeys.ENABLED));
        result.put(SiteConfigKeys.REVIEW_REQUIRED, value.get(SiteConfigKeys.REVIEW_REQUIRED));
        return result;
    }

    /**
     * 校验可选的建站日期，分别提示格式错误和不存在的日期。
     *
     * @param value 配置中的原始日期
     * @return 校验后的日期文本，未设置时返回 null
     */
    private String startDate(Object value) {
        if (value == null) {
            return null;
        }
        String date = text(SiteMessages.SITE_START_DATE, value, 10, 10);
        try {
            if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || LocalDate.parse(date).getYear() < 1) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                        SiteMessages.INVALID_START_DATE_FORMAT);
            }
        } catch (DateTimeParseException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.INVALID_START_DATE);
        }
        return date;
    }

    /**
     * 内层文本同样按 Unicode 字符校验，不让数字或 null 冒充字符串。
     *
     * @param name 字段名称
     * @param value 原始字段值
     * @param min 最少字符数
     * @param max 最多字符数
     * @return 去除首尾空白的文本
     */
    private String text(String name, Object value, int min, int max) {
        if (!(value instanceof String text)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.REQUIRED_TEXT.formatted(name));
        }
        String clean = text.strip();
        int length = clean.codePointCount(0, clean.length());
        if (length < min || length > max) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.TEXT_LENGTH_RANGE.formatted(name, min, max));
        }
        return clean;
    }

    /**
     * 解析并校验已保存的配置，损坏时返回 503，避免泄露原始配置。
     *
     * @param row 站点配置记录
     * @return 通过校验的配置资料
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
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE,
                    SiteMessages.SITE_CONFIG_UNAVAILABLE);
        }
    }

    /**
     * 计算配置版本，只包含已保存的业务字段，不受数据库更新时间或 JSON 属性顺序影响。
     *
     * @param row 站点配置记录
     * @return 站点配置详情及版本
     */
    private ConfigProfileVO profile(BlogSiteConfig row) {
        ConfigVO value = view(row);
        String json = jsonMapper.writeValueAsString(Arrays.asList(
                value.getConfigKey(), value.getConfigValue(), value.getDescription(), value.getIsPublic()));
        return ConfigProfileVO.builder()
                .config(value)
                .revision(RevisionUtils.formatDigest(json))
                .build();
    }

    /**
     * 用锁内读取的配置校验版本，防止覆盖其他人的修改。
     *
     * @param row 站点配置记录
     * @param revision 客户端提交的版本
     */
    private void checkRevision(BlogSiteConfig row, String revision) {
        RevisionUtils.check(profile(row).getRevision(), revision, SiteMessages.CONFIG_REVISION_CONFLICT);
    }

    /**
     * 配置字段错误只返回通用提示，不回显可能误填的敏感值。
     *
     * @return 配置项校验异常
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_CONFIG_ITEMS);
    }
}
