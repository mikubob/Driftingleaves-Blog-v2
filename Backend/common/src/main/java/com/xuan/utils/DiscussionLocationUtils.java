package com.xuan.utils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 讨论定位工具类 - 提供评论与留言楼层树根节点回溯及回复分页定位能力
 * 支持从任意回复节点向上查找顶层主记录，并按既定顺序计算所在会话回复页码与分页切片。
 */
public final class DiscussionLocationUtils {

    private DiscussionLocationUtils() {
    }

    /**
     * 沿父节点链路回溯查找目标记录所属的顶层主记录 ID
     * 遍历过程中使用已访问集合防环；当父链断裂或出现环路时返回 null 表示无法定位。
     *
     * @param <T>      讨论节点类型
     * @param id       起始节点 ID
     * @param nodes    节点 ID 到节点对象的映射表
     * @param parentId 提取节点父 ID 的函数（顶层主记录返回 null）
     * @return 顶层主记录 ID；父链缺失或存在环路时返回 null
     */
    public static <T> Long rootId(long id, Map<Long, T> nodes, Function<T, Long> parentId) {
        // 1. 记录已访问节点，避免沿异常环路陷入死循环
        Set<Long> seen = new HashSet<>();
        Long currentId = id;
        while (seen.add(currentId)) {
            T node = nodes.get(currentId);
            if (node == null) {
                return null;
            }
            // 2. 沿父链持续向上回溯，直至找到无父节点的顶层主记录
            Long parent = parentId.apply(node);
            if (parent == null) {
                return currentId;
            }
            currentId = parent;
        }
        return null;
    }

    /**
     * 定位指定评论或留言所属会话的回复分页结果
     * 保留输入列表原有的展示顺序；当未显式指定页码时自动计算目标记录所在页码，父链断开或成环时返回 null。
     *
     * @param <T>           讨论节点类型
     * @param id            需要定位的目标记录 ID
     * @param nodes         按展示顺序排列的全部候选讨论节点列表
     * @param nodeId        提取节点自身 ID 的函数
     * @param parentId      提取节点父 ID 的函数
     * @param requestedPage 客户端请求的页码；传 null 时自动定位 id 所在页
     * @param pageSize      每页回复展示条数
     * @return 包含顶层主记录 ID、分页统计与当前页回复 ID 列表的结果；无法定位时返回 null
     */
    public static <T> ConversationPage conversationPage(long id, List<T> nodes, Function<T, Long> nodeId,
                                                        Function<T, Long> parentId,
                                                        Integer requestedPage, int pageSize) {
        // 1. 建立节点 ID 索引与父节点到直接子回复的邻接索引
        Map<Long, T> byId = new HashMap<>();
        Map<Long, List<Long>> children = new HashMap<>();
        for (T node : nodes) {
            Long currentId = nodeId.apply(node);
            byId.put(currentId, node);
            children.computeIfAbsent(parentId.apply(node), key -> new ArrayList<>()).add(currentId);
        }

        // 2. 沿父链回溯定位会话顶层根节点
        Long root = rootId(id, byId, parentId);
        if (root == null) {
            return null;
        }

        // 3. 广度收集该根节点下的全部后代回复并去重
        Set<Long> selected = new HashSet<>();
        List<Long> descendants = new ArrayList<>(children.getOrDefault(root, List.of()));
        for (int index = 0; index < descendants.size(); index++) {
            long current = descendants.get(index);
            if (selected.add(current)) {
                descendants.addAll(children.getOrDefault(current, List.of()));
            }
        }

        // 4. 保留原始节点顺序筛选全部回复，再计算目标页码并截取当前页切片
        List<Long> ordered = nodes.stream().map(nodeId).filter(selected::contains).toList();
        int page = requestedPage == null ? Math.max(0, ordered.indexOf(id)) / pageSize + 1 : requestedPage;
        int total = ordered.size();
        int from = Math.min(total, (page - 1) * pageSize);
        List<Long> replyIds = ordered.subList(from, Math.min(total, from + pageSize));
        long totalPages = (total + (long) pageSize - 1) / pageSize;
        return new ConversationPage(root, page, Integer.toString(total), Long.toString(totalPages), replyIds);
    }

    /**
     * 会话回复分页定位结果记录 - 保存顶层主记录 ID、分页统计与当前页回复 ID 列表
     *
     * @param rootId     会话顶层主记录 ID
     * @param page       当前定位或请求的页码（从 1 开始）
     * @param total      该会话下回复总条数的十进制字符串
     * @param totalPages 该会话下回复总页数的十进制字符串
     * @param replyIds   当前页包含的回复 ID 列表
     */
    public record ConversationPage(long rootId, int page, String total, String totalPages, List<Long> replyIds) {
    }
}
