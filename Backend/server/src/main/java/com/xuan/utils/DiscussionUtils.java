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

/**
 * 讨论区公共规则工具类 - 统一处理评论与留言的树形可见性判定与站点开关配置解析
 * 严格沿父链校验祖先节点审核状态、环路与悄悄话权限，防止子回复绕过父节点隐藏状态泄露；同时对非公开站点开关 JSON 执行格式与体积安全校验。
 */
public final class DiscussionUtils {

    /**
     * 工具类禁止外部实例化
     */
    private DiscussionUtils() {
    }

    /**
     * 计算匿名公开访客可见的评论 ID 集合
     * 仅当评论本身及其全部祖先评论均审核通过且父链完整无环时才视为公开可见。
     *
     * @param nodes 同一文章下的全部候选评论节点列表
     * @return 公开可见的评论 ID 集合
     */
    public static Set<Long> visible(List<BlogComment> nodes) {
        return visible(nodes, null);
    }

    /**
     * 计算指定读者当前可见的评论 ID 集合
     * 沿父链逐级校验并记忆化缓存结果：审核未通过的评论仅允许其本人查看，其余访客不可见且其子回复一并隐藏。
     *
     * @param nodes 同一文章下的全部候选评论节点列表
     * @param viewer 当前查看者的用户 ID，匿名访客传 null
     * @return 当前读者可见的评论 ID 集合
     */
    public static Set<Long> visible(List<BlogComment> nodes, Long viewer) {
        // 1. 构建评论 ID 到实体的快速索引与记忆化可见性缓存
        Map<Long, BlogComment> byId = new HashMap<>();
        nodes.forEach(node -> byId.put(node.getCommentId(), node));
        Map<Long, Boolean> visible = new HashMap<>();

        // 2. 从每个节点沿父链上溯判定可见性，检测循环引用或缺失父节点并批量回填路径结论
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

        // 3. 收集所有判定为可见的评论 ID
        Set<Long> result = new HashSet<>();
        visible.forEach((id, allowed) -> {
            if (allowed) {
                result.add(id);
            }
        });
        return result;
    }

    /**
     * 将留言列表构建为以留言 ID 为键的查找映射，便于沿父链回溯
     *
     * @param nodes 留言节点列表
     * @return 留言 ID 到留言实体的映射
     */
    public static Map<Long, BlogMessage> index(List<BlogMessage> nodes) {
        Map<Long, BlogMessage> result = new HashMap<>();
        nodes.forEach(node -> result.put(node.getMessageId(), node));
        return result;
    }

    /**
     * 判定指定读者能否查看某条留言（包含审核状态与悄悄话权限校验）
     * 从目标留言追溯至根留言后再自顶向下逐层校验：任一上级缺失、成环、未过审（非本人）或越权查看悄悄话分支均返回 false。
     *
     * @param id 目标留言 ID
     * @param nodes 留言 ID 索引映射
     * @param viewer 当前查看者的用户 ID，匿名访客传 null
     * @return 当前读者有权查看返回 true，否则返回 false
     */
    public static boolean visible(long id, Map<Long, BlogMessage> nodes, Long viewer) {
        // 1. 沿父链收集完整路径，同时阻断环形引用与缺失祖先的断链节点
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

        // 2. 反转为自根向下的顺序，逐层校验审核可见性与悄悄话分支的作者/发起人归属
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

    /**
     * 校验并解析评论或留言模块的非公开站点开关配置
     * 严格要求配置私有、UTF-8 长度不超过 16 KiB，且仅包含 enabled 与 reviewRequired 两个布尔字段；异常时抛出 503 且不回显配置原文。
     *
     * @param config 数据库查询到的站点配置记录
     * @param json Jackson JSON 解析器
     * @param unavailableMessage 配置不可用时对外返回的错误文案
     * @return 校验通过的 JSON 配置对象节点
     */
    public static JsonNode settings(BlogSiteConfig config, JsonMapper json, String unavailableMessage) {
        // 1. 先检查配置存在性、私有标记与体积上限，拒绝过大或误公开的脏配置
        if (config == null || config.getIsPublic() != SiteConfigConstant.PRIVATE || config.getConfigValue() == null
                || config.getConfigValue().getBytes(StandardCharsets.UTF_8).length > SiteConfigConstant.MAX_JSON_BYTES) {
            throw unavailable(unavailableMessage);
        }

        // 2. 解析 JSON 并强制校验仅包含启用与先审后发两项布尔开关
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

    /**
     * 构造讨论配置异常对应的 503 服务不可用业务异常
     *
     * @param message 错误提示文案
     * @return 503 业务异常对象
     */
    private static BusinessException unavailable(String message) {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, message);
    }
}
