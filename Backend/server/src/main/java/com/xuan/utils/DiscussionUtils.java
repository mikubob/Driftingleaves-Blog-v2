package com.xuan.utils;

import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogMessage;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 评论与留言共用的开关、审核和可见性规则。 */
public final class DiscussionUtils {

    private DiscussionUtils() {
    }

    /** 返回公开可见的评论 ID，评论及其全部上级都须审核通过。 */
    public static Set<Long> visible(List<BlogComment> nodes) {
        return visible(nodes, null);
    }

    /** 返回当前读者可见的评论 ID，逐级检查时仅允许作者查看自己未通过审核的评论。 */
    public static Set<Long> visible(List<BlogComment> nodes, Long viewer) {
        Map<Long, BlogComment> byId = new HashMap<>();
        nodes.forEach(node -> byId.put(node.getCommentId(), node));
        Map<Long, Boolean> visible = new HashMap<>();
        // 沿父链判断可见性并复用已有结论
        for (BlogComment start : nodes) {
            List<Long> path = new ArrayList<>();
            Set<Long> seen = new HashSet<>();
            BlogComment node = start;
            boolean allowed = true;
            while (node != null) {
                if (visible.containsKey(node.getCommentId())) {
                    allowed = visible.get(node.getCommentId());
                    break;
                }
                if (!seen.add(node.getCommentId())
                        || (node.getStatus() != StatusConstant.REVIEW_APPROVED && (viewer == null || !Objects.equals(viewer, node.getUserId())))) {
                    allowed = false;
                    break;
                }
                path.add(node.getCommentId());
                if (node.getParentId() != null && !byId.containsKey(node.getParentId())) {
                    allowed = false;
                    break;
                }
                node = node.getParentId() == null ? null : byId.get(node.getParentId());
            }
            for (long descendant : path) {
                visible.put(descendant, allowed);
            }
        }
        // 只收集允许展示的评论编号
        Set<Long> result = new HashSet<>();
        visible.forEach((id, allowed) -> {
            if (allowed) {
                result.add(id);
            }
        });
        return result;
    }

    /** 按留言 ID 建立索引，方便逐级查找上级留言。 */
    public static Map<Long, BlogMessage> index(List<BlogMessage> nodes) {
        Map<Long, BlogMessage> result = new HashMap<>();
        nodes.forEach(node -> result.put(node.getMessageId(), node));
        return result;
    }

    /** 从根留言逐级检查当前读者能否查看留言，上级缺失或出现循环时返回 false。 */
    public static boolean visible(long id, Map<Long, BlogMessage> nodes, Long viewer) {
        // 沿父链收集留言并检测循环
        List<BlogMessage> path = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        BlogMessage row = nodes.get(id);
        while (row != null) {
            if (!seen.add(row.getMessageId())) {
                return false;
            }
            path.add(row);
            if (row.getParentId() == null) {
                break;
            }
            row = nodes.get(row.getParentId());
            if (row == null) {
                return false;
            }
        }
        if (path.isEmpty()) {
            return false;
        }
        // 从根留言开始逐层检查可见性
        Collections.reverse(path);
        Long recipient = null;
        for (BlogMessage node : path) {
            boolean own = Objects.equals(viewer, node.getUserId());
            if (node.getStatus() != StatusConstant.REVIEW_APPROVED && !own) {
                return false;
            }
            if (recipient == null && node.getIsSecret() == ContentConstant.MESSAGE_SECRET) {
                recipient = node.getUserId();
            }
            if (recipient != null && !Objects.equals(viewer, recipient) && !own) {
                return false;
            }
        }
        return true;
    }

    /** 解析未公开且不超过 16 KiB 的配置，配置缺失或无效时抛出 503 异常，不回显配置内容。 */
    public static JsonNode settings(BlogSiteConfig config, JsonMapper json, String unavailableMessage) {
        // 先检查记录是否存在、是否公开以及大小，避免解析无效配置。
        if (config == null || config.getIsPublic() != SiteConfigConstant.PRIVATE || config.getConfigValue() == null
                || config.getConfigValue().getBytes(StandardCharsets.UTF_8).length > SiteConfigConstant.MAX_JSON_BYTES) {
            throw unavailable(unavailableMessage);
        }
        // 只接受启用和审核两项开关，失败时不回显配置原文。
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
