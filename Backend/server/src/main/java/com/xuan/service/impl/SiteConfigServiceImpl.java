package com.xuan.service.impl;

import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.service.ISiteConfigService;
import com.xuan.utils.FileUrlUtils;
import com.xuan.vo.ConfigVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 站点配置服务实现类
 * 按允许的配置键管理全站设置，配置内容与图片引用在同一事务内更新。
 */
@Service
@RequiredArgsConstructor
public class SiteConfigServiceImpl implements ISiteConfigService {

    /**
     * 允许读取与维护的站点配置键白名单
     */
    private static final Set<String> KEYS = Set.of(SiteConfigConstant.SITE, SiteConfigConstant.COMMENT, SiteConfigConstant.MESSAGE);

    /**
     * 站点配置数据访问层
     */
    private final SiteConfigMapper siteConfigMapper;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * JSON 序列化与反序列化工具
     */
    private final JsonMapper jsonMapper;

    /**
     * 文件引用解析与同步工具类
     */
    private final FileUrlUtils fileUrls;

    /**
     * 查询允许公开展示的站点配置
     * 仅返回标记为公开的配置项并缓存结果，避免泄露评论或留言审核策略等私有开关。
     *
     * @return 允许公开访问的站点配置列表
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.CONFIGS, key = "'all'", unless = "#result == null")
    public List<ConfigVO> publicConfigs() {
        return siteConfigMapper.configs(true).stream().map(this::view).toList();
    }

    /**
     * 查询后台白名单内的全部站点配置
     * 具备配置查询权限的后台账号均可查看全部三类配置项。
     *
     * @return 白名单内的全部站点配置列表
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ConfigVO> listConfigs() {
        adminGuard.requireScope("blog:config:query");
        return siteConfigMapper.configs(false).stream().map(this::view).toList();
    }

    /**
     * 根据配置键查询站点配置详情
     * 在同一只读事务中先校验权限，再检查配置键白名单与记录存在性。
     *
     * @param key 配置键
     * @return 校验解析后的站点配置详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConfigVO detail(String key) {
        // 1. 校验后台配置查询权限与配置键白名单
        adminGuard.requireScope("blog:config:query");
        requireKey(key);

        // 2. 查询配置记录并转换为校验后的视图
        BlogSiteConfig row = requireConfig(siteConfigMapper.selectById(key));
        return view(row);
    }

    /**
     * 更新指定站点配置
     * 在同一事务内完成字段策略校验、数据库更新和图片引用同步，修改站点信息时自动清除公开缓存。
     *
     * @param key 配置键
     * @param request 站点配置写入参数
     * @return 更新并回查后的站点配置详情
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:config", permission = "blog:config:update")
    @CacheEvict(cacheNames = {CacheConstant.CONFIGS, CacheConstant.RSS, CacheConstant.SITEMAP},
            allEntries = true, condition = "#p0 == '" + SiteConfigConstant.SITE + "'")
    public ConfigVO update(String key, ConfigWriteDTO request) {
        // 1. 校验更新权限、配置键白名单及现有记录存在性
        adminGuard.requireScope("blog:config:update");
        requireKey(key);
        BlogSiteConfig row = siteConfigMapper.selectById(key);
        requireConfig(row);

        // 2. 按配置类型校验字段白名单与公开范围，并写入数据库
        Map<String, Object> value = policy(key, request.getConfigValue(), request.getIsPublic());
        row.setConfigValue(jsonMapper.writeValueAsString(value));
        row.setDescription(request.getDescription());
        row.setIsPublic(request.getIsPublic());
        siteConfigMapper.updateConfig(row);

        // 3. 同步配置内容中的图片引用，并回查最新配置返回
        fileUrls.images("CONFIG", key, row.getConfigValue());
        BlogSiteConfig saved = siteConfigMapper.selectById(key);
        return view(saved);
    }

    /**
     * 校验配置键是否在允许的白名单内
     * 未知配置键统一抛出 404 异常。
     *
     * @param key 待校验的配置键
     */
    private void requireKey(String key) {
        if (!KEYS.contains(key)) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.CONFIG_NOT_FOUND);
        }
    }

    /**
     * 确认站点配置记录已存在
     * 更新操作不自动补建缺失的配置行，不存在时抛出 404 异常。
     *
     * @param row 数据库查询得到的站点配置记录
     * @return 已确认存在的站点配置实体
     */
    private BlogSiteConfig requireConfig(BlogSiteConfig row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.CONFIG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 按配置类型校验配置值并整理为固定顺序的有序映射
     * 限制单条配置 JSON 总字节大小，并严格校验站点信息与评论/留言开关的字段白名单、类型和公开属性。
     *
     * @param key 配置键
     * @param value 待校验的配置对象
     * @param isPublic 是否公开标识
     * @return 按固定字段顺序整理后的合法配置项
     */
    private Map<String, Object> policy(String key, Map<String, Object> value, int isPublic) {
        // 1. 限制单条配置 JSON 序列化后的 UTF-8 字节大小不超过上限（16 KiB）
        String json = jsonMapper.writeValueAsString(value);
        if (json.getBytes(StandardCharsets.UTF_8).length > SiteConfigConstant.MAX_JSON_BYTES) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.CONFIG_TOO_LARGE);
        }

        // 2. 站点基础信息配置：严格核对白名单字段、文本长度与建站日期格式
        Map<String, Object> result = new LinkedHashMap<>();
        if (SiteConfigConstant.SITE.equals(key)) {
            if (!value.keySet().equals(Set.of("title", "description", "icp", "publicSecurityRecord", "startDate"))) {
                throw invalid();
            }
            result.put("title", text(MessageConstant.SITE_TITLE, value.get("title"), 1, 100));
            result.put("description", text(MessageConstant.SITE_DESCRIPTION, value.get("description"), 0, 500));
            result.put("icp", text(MessageConstant.ICP_RECORD, value.get("icp"), 0, 100));
            result.put("publicSecurityRecord", text(MessageConstant.PUBLIC_SECURITY_RECORD, value.get("publicSecurityRecord"), 0, 100));

            result.put("startDate", startDate(value.get("startDate")));
            return result;
        }

        // 3. 评论与留言开关配置：必须保持私有，且仅允许包含两个布尔开关字段
        if (isPublic != SiteConfigConstant.PRIVATE) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.PRIVATE_DISCUSSION_CONFIG);
        }
        if (!value.keySet().equals(Set.of(SiteConfigConstant.ENABLED, SiteConfigConstant.REVIEW_REQUIRED))) {
            throw invalid();
        }
        if (!(value.get(SiteConfigConstant.ENABLED) instanceof Boolean)
                || !(value.get(SiteConfigConstant.REVIEW_REQUIRED) instanceof Boolean)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_DISCUSSION_SWITCH);
        }
        result.put(SiteConfigConstant.ENABLED, value.get(SiteConfigConstant.ENABLED));
        result.put(SiteConfigConstant.REVIEW_REQUIRED, value.get(SiteConfigConstant.REVIEW_REQUIRED));
        return result;
    }

    /**
     * 校验可选的建站日期
     * 区分日期格式错误与历法中不存在的无效日期并分别给出提示。
     *
     * @param value 配置中的原始日期值
     * @return 校验通过的 yyyy-MM-dd 日期字符串，未设置时返回 null
     */
    private String startDate(Object value) {
        // 1. 允许未设置建站日期，非空时先校验字符串类型和固定长度
        if (value == null) {
            return null;
        }
        String date = text(MessageConstant.SITE_START_DATE, value, 10, 10);

        // 2. 校验格式并解析为真实公历日期，排除非法年份与无效日期
        try {
            if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || LocalDate.parse(date).getYear() < 1) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                        MessageConstant.INVALID_START_DATE_FORMAT);
            }
        } catch (DateTimeParseException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_START_DATE);
        }
        return date;
    }

    /**
     * 校验配置内层文本字段
     * 拒绝数字或 null 冒充字符串，去除首尾空白后按 Unicode 码点数校验长度范围。
     *
     * @param name 字段显示名称（用于错误提示）
     * @param value 原始字段值
     * @param min 允许的最少字符数
     * @param max 允许的最多字符数
     * @return 去除首尾空白后的合法文本
     */
    private String text(String name, Object value, int min, int max) {
        // 1. 确认配置项为字符串类型
        if (!(value instanceof String text)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.REQUIRED_TEXT.formatted(name));
        }

        // 2. 去除首尾空白并按 Unicode 字符数核对长度区间
        String clean = text.strip();
        int length = clean.codePointCount(0, clean.length());
        if (length < min || length > max) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.TEXT_LENGTH_RANGE.formatted(name, min, max));
        }
        return clean;
    }

    /**
     * 解析并校验已持久化的站点配置
     * 若数据库中配置 JSON 损坏或不满足策略要求，统一返回 503，防止直接泄露原始配置内容。
     *
     * @param row 站点配置数据库记录
     * @return 通过策略校验的配置视图对象
     */
    private ConfigVO view(BlogSiteConfig row) {
        try {
            // 1. 反序列化数据库中的配置 JSON
            Map<String, Object> raw = jsonMapper.readValue(row.getConfigValue(), new TypeReference<Map<String, Object>>() { });
            if (raw == null) {
                throw invalid();
            }

            // 2. 按最新策略复核并组装对外配置视图
            return ConfigVO.builder()
                    .configKey(row.getConfigKey())
                    .configValue(policy(row.getConfigKey(), raw, row.getIsPublic()))
                    .description(row.getDescription())
                    .isPublic(row.getIsPublic())
                    .updateTime(row.getUpdateTime())
                    .build();
        } catch (JacksonException | BusinessException exception) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.SITE_CONFIG_UNAVAILABLE);
        }
    }

    /**
     * 构造通用的配置项校验异常
     * 仅返回统一错误提示，避免回显误填的敏感值或非法字段名。
     *
     * @return 400 参数校验业务异常
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_CONFIG_ITEMS);
    }
}
