package com.xuan.support;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/** 校验评论和留言的启用开关与审核开关。 */
public final class DiscussionConfig {

    private DiscussionConfig() {
    }

    /**
     * 解析未公开且不超过 16 KiB 的配置，配置缺失或无效时抛出 503 异常，不回显配置内容。
     *
     * @param config 已锁定的站点配置行
     * @param json JSON 解析器
     * @param unavailableMessage 不可用时的错误提示
     * @return 含 enabled 与 reviewRequired 两项布尔值的 JSON 节点
     */
    public static JsonNode parse(BlogSiteConfig config, JsonMapper json, String unavailableMessage) {
        // 1. 先检查记录是否存在、是否公开以及大小，避免解析无效配置。
        if (config == null || config.getIsPublic() != SiteConfigConstant.PRIVATE || config.getConfigValue() == null
                || config.getConfigValue().getBytes(StandardCharsets.UTF_8).length > SiteConfigConstant.MAX_JSON_BYTES) {
            throw unavailable(unavailableMessage);
        }
        // 2. 只接受启用和审核两项开关，失败时不回显配置原文。
        try {
            JsonNode node = json.readTree(config.getConfigValue());
            if (node == null || !node.isObject() || node.size() != 2
                    || !node.path(SiteConfigConstant.ENABLED).isBoolean()
                    || !node.path(SiteConfigConstant.REVIEW_REQUIRED).isBoolean()) {
                throw unavailable(unavailableMessage);
            }
            return node;
        } catch (JacksonException exception) {
            throw unavailable(unavailableMessage);
        }
    }

    /** 将讨论配置异常转换为服务不可用响应。 */
    private static BusinessException unavailable(String message) {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, message);
    }
}
