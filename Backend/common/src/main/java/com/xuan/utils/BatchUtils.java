package com.xuan.utils;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 批量目标按 ID 升序加锁。 */
public final class BatchUtils {

    private BatchUtils() {
    }

    /**
     * 将字符串 ID 转为 Long 并升序排列，供调用方依次加锁。
     *
     * @param ids 字符串 ID 列表
     * @return 升序排列的 Long ID 列表
     */
    public static List<Long> ids(List<String> ids) {
        return ids.stream().map(IdUtils::parse).sorted().toList();
    }

    /** 父子混选时每条回复仅入队一次，保留未选中的同级分支。 */
    public static List<Long> branches(List<Long> ids, Map<Long, List<Long>> children) {
        Set<Long> selected = new TreeSet<>(ids);
        ArrayDeque<Long> queue = new ArrayDeque<>(ids);
        while (!queue.isEmpty()) {
            for (long child : children.getOrDefault(queue.remove(), List.of())) {
                if (selected.add(child)) {
                    queue.add(child);
                }
            }
        }
        return List.copyOf(selected);
    }
}
