package com.xuan.support;

import com.xuan.constant.ContentConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 沿父链检查评论和留言的审核状态，私密留言另行核对参与者。 */
public final class DiscussionVisibility {

    private DiscussionVisibility() {
    }

    /**
     * 返回公开可见的评论 ID，评论及其全部上级都须审核通过。
     *
     * @param nodes 待检查的评论节点
     * @return 可见的评论 ID 集合
     */
    public static Set<Long> visible(List<BlogComment> nodes) {
        return visible(nodes, null);
    }

    /**
     * 返回当前读者可见的评论 ID，逐级检查时仅允许作者查看自己未通过审核的评论。
     *
     * @param nodes 待检查的评论节点
     * @param viewer 当前读者 ID，匿名访问为 null
     * @return 可见的评论 ID 集合
     */
    public static Set<Long> visible(List<BlogComment> nodes, Long viewer) {
        // 1. 按编号索引评论
        Map<Long, BlogComment> byId = new HashMap<>();
        nodes.forEach(node -> byId.put(node.getCommentId(), node));
        Map<Long, Boolean> visible = new HashMap<>();
        // 2. 沿父链判断可见性并复用已有结论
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
        // 3. 只收集允许展示的评论编号
        Set<Long> result = new HashSet<>();
        visible.forEach((id, allowed) -> {
            if (allowed) {
                result.add(id);
            }
        });
        return result;
    }

    /**
     * 按留言 ID 建立索引，方便逐级查找上级留言。
     *
     * @param nodes 待检查的留言节点
     * @return 按留言 ID 索引的节点
     */
    public static Map<Long, BlogMessage> index(List<BlogMessage> nodes) {
        Map<Long, BlogMessage> result = new HashMap<>();
        nodes.forEach(node -> result.put(node.getMessageId(), node));
        return result;
    }

    /**
     * 从根留言逐级检查当前读者能否查看留言，上级缺失或出现循环时返回 false。
     *
     * @param id 留言 ID
     * @param nodes 按留言 ID 建立的节点索引
     * @param viewer 当前读者 ID，匿名访问为 null
     * @return 目标留言及其全部上级是否对读者可见
     */
    public static boolean visible(long id, Map<Long, BlogMessage> nodes, Long viewer) {
        // 1. 沿父链收集留言并检测循环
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
        // 2. 从根留言开始逐层检查可见性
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
}
