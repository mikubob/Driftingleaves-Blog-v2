package com.xuan.policy;

import com.xuan.constant.ErrorCode;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/**
 * 检查评论和留言开关，只读取未公开且不超过 16 KiB 的配置。
 */
public final class DiscussionConfigPolicy {

    private DiscussionConfigPolicy() {
    }

    /**
     * 解析并校验讨论开关配置，缺失或格式异常统一返回 503，不回显内部配置内容。
     *
     * @param config 已锁定的站点配置行
     * @param json JSON 解析器
     * @param unavailableMessage 不可用时的错误提示
     * @return 含 enabled 与 reviewRequired 两项布尔值的 JSON 节点
     */
    public static JsonNode parse(BlogSiteConfig config, JsonMapper json, String unavailableMessage) {
        // 1. 先检查记录是否存在、是否公开以及大小，避免解析无效配置。
        if (config == null || config.getIsPublic() != SiteConfigKeys.PRIVATE || config.getConfigValue() == null
                || config.getConfigValue().getBytes(StandardCharsets.UTF_8).length > SiteConfigKeys.MAX_JSON_BYTES) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, unavailableMessage);
        }
        // 2. 只接受启用和审核两项开关，失败时不回显配置原文。
        try {
            JsonNode node = json.readTree(config.getConfigValue());
            if (node == null || !node.isObject() || node.size() != 2
                    || !node.path(SiteConfigKeys.ENABLED).isBoolean()
                    || !node.path(SiteConfigKeys.REVIEW_REQUIRED).isBoolean()) {
                throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, unavailableMessage);
            }
            return node;
        } catch (JacksonException exception) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, unavailableMessage);
        }
    }
}
