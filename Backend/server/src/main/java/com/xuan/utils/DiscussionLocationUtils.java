package com.xuan.utils;

import com.xuan.dto.DiscussionConversationQueryDTO;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 查找讨论主记录并计算回复的分页位置。
 */
public final class DiscussionLocationUtils {

    private DiscussionLocationUtils() {
    }

    /**
     * 查找顶层节点，父链断开或有环时无法定位。
     */
    public static <T> Long rootId(long id, Map<Long, T> nodes, Function<T, Long> parentId) {
        // 1. 记录已访问节点，避免沿环路反复查找
        Set<Long> seen = new HashSet<>();
        Long currentId = id;
        while (seen.add(currentId)) {
            T node = nodes.get(currentId);
            if (node == null) {
                return null;
            }
            // 2. 沿父链回溯到没有父节点的根
            Long parent = parentId.apply(node);
            if (parent == null) {
                return currentId;
            }
            currentId = parent;
        }
        return null;
    }

    /**
     * 按节点原有顺序分页，未指定页码时定位当前记录，父链断开或有环时返回空。
     */
    public static <T> ConversationPage conversationPage(long id, List<T> nodes, Function<T, Long> nodeId,
                                                        Function<T, Long> parentId,
                                                        DiscussionConversationQueryDTO query) {
        // 1. 建立节点和子回复索引
        Map<Long, T> byId = new HashMap<>();
        Map<Long, List<Long>> children = new HashMap<>();
        for (T node : nodes) {
            Long currentId = nodeId.apply(node);
            byId.put(currentId, node);
            children.computeIfAbsent(parentId.apply(node), key -> new ArrayList<>()).add(currentId);
        }

        // 2. 沿父链定位会话根节点
        Long root = rootId(id, byId, parentId);
        if (root == null) {
            return null;
        }

        // 3. 收集根节点下的所有回复并去重
        Set<Long> selected = new HashSet<>();
        List<Long> descendants = new ArrayList<>(children.getOrDefault(root, List.of()));
        for (int index = 0; index < descendants.size(); index++) {
            long current = descendants.get(index);
            if (selected.add(current)) {
                descendants.addAll(children.getOrDefault(current, List.of()));
            }
        }

        // 4. 保留原始顺序后截取目标页
        List<Long> ordered = nodes.stream().map(nodeId).filter(selected::contains).toList();
        int pageSize = query.getPageSize();
        int page = query.getPage() == null ? Math.max(0, ordered.indexOf(id)) / pageSize + 1 : query.getPage();
        int total = ordered.size();
        int from = Math.min(total, (page - 1) * pageSize);
        List<Long> replyIds = ordered.subList(from, Math.min(total, from + pageSize));
        long totalPages = (total + (long) pageSize - 1) / pageSize;
        return new ConversationPage(root, page, Integer.toString(total), Long.toString(totalPages), replyIds);
    }

    /**
     * 保存主记录id、分页统计和当前页的回复id。
     */
    public record ConversationPage(long rootId, int page, String total, String totalPages, List<Long> replyIds) {
    }
}
