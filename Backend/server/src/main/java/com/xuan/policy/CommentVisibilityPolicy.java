package com.xuan.policy;

import com.xuan.constant.StatusConstant;
import com.xuan.model.CommentNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 逐级检查评论及其上级评论，确定读者可见的评论。 */
public final class CommentVisibilityPolicy {

    private CommentVisibilityPolicy() {
    }

    /**
     * 返回公开可见的评论 ID，评论及其全部上级都须审核通过。
     *
     * @param nodes 待检查的评论节点
     * @return 可见的评论 ID 集合
     */
    public static Set<Long> visible(List<CommentNode> nodes) {
        return visible(nodes, null);
    }

    /**
     * 返回当前读者可见的评论 ID，逐级检查时仅允许作者查看自己未通过审核的评论。
     *
     * @param nodes 待检查的评论节点
     * @param viewer 当前读者 ID，匿名访问为 null
     * @return 可见的评论 ID 集合
     */
    public static Set<Long> visible(List<CommentNode> nodes, Long viewer) {
        // 1. 按编号索引评论
        Map<Long, CommentNode> byId = new HashMap<>();
        nodes.forEach(node -> byId.put(node.getCommentId(), node));
        Map<Long, Boolean> visible = new HashMap<>();
        // 2. 沿父链判断可见性并复用已有结论
        for (CommentNode start : nodes) {
            List<Long> path = new ArrayList<>();
            Set<Long> seen = new HashSet<>();
            CommentNode node = start;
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
}
