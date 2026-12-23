package com.xuan.utils;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.exception.BusinessException;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 批量操作工具类 - 提供批量目标 ID 解析、命中数量一致性校验以及树形子分支展开能力
 * 供后台批量删除、批量审核、批量状态变更及评论/留言级联处理等业务复用。
 */
public final class BatchUtils {

    private BatchUtils() {
    }

    /**
     * 将字符串形式的 ID 集合解析为 Long 并按升序排列
     * 升序排列有助于数据库批量加锁时保持一致的锁获取顺序，降低死锁风险。
     *
     * @param ids 待解析的十进制字符串 ID 列表
     * @return 解析并升序排列后的不可变 Long ID 列表
     */
    public static List<Long> ids(List<String> ids) {
        return ids.stream().map(IdUtils::parse).sorted().toList();
    }

    /**
     * 校验实际查得或命中的记录数与目标 ID 数量完全一致
     * 若存在任一目标记录缺失，直接抛出 404 异常以终止整批事务操作。
     *
     * @param ids     期望操作的去重目标 ID 列表
     * @param count   实际查询或命中的记录条数
     * @param message 记录缺失时展示给用户的错误提示
     * @throws BusinessException 实际数量与期望不一致时抛出 404 异常
     */
    public static void requireCount(List<Long> ids, int count, String message) {
        if (count != ids.size()) {
            throw new BusinessException(404, ErrorCodeConstant.NOT_FOUND, message);
        }
    }

    /**
     * 基于父子邻接表广度优先展开所选节点及其全部后代节点
     * 父子节点同时被选中时每条节点仅入队处理一次，同时保留未被选中的同级分支，最终返回升序去重列表。
     *
     * @param ids      初始选中的节点 ID 列表
     * @param children 父节点 ID 到直接子节点 ID 列表的映射关系
     * @return 包含初始节点及所有后代节点的升序不可变 ID 列表
     */
    public static List<Long> branches(List<Long> ids, Map<Long, List<Long>> children) {
        // 1. 使用有序集合记录已选中节点，同时初始化广度优先遍历队列
        Set<Long> selected = new TreeSet<>(ids);
        ArrayDeque<Long> queue = new ArrayDeque<>(ids);
        // 2. 逐层展开子节点并去重入队，防止环路或父子混选导致重复遍历
        while (!queue.isEmpty()) {
            for (long child : children.getOrDefault(queue.remove(), List.of())) {
                if (selected.add(child)) {
                    queue.add(child);
                }
            }
        }
        // 3. 返回不可变升序节点列表
        return List.copyOf(selected);
    }
}
