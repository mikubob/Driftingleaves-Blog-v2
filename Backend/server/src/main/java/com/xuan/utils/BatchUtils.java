package com.xuan.utils;

import com.xuan.dto.BatchItemDTO;
import com.xuan.vo.BatchVersionVO;
import com.xuan.vo.BatchVersionsVO;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 批量操作工具，按 ID 数值升序排序供加锁使用，结果按用户选择顺序返回。
 */
public final class BatchUtils {

    private BatchUtils() {
    }

    /**
     * 按 ID 数值升序排列批量目标，输入格式由接口校验，排序后 ID 仍为字符串。
     *
     * @param items 批量操作项
     * @return 按 ID 数值升序排列的副本
     */
    public static List<BatchItemDTO> sorted(List<BatchItemDTO> items) {
        return items.stream()
                .sorted(Comparator.comparingLong(item -> IdUtils.parse(item.getId())))
                .toList();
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

    /**
     * 按原选择顺序返回每条记录的新版本，不附带详情。
     *
     * @param items 原始批量请求项
     * @param versions 各记录 ID 对应的最新版本号
     * @return 按输入顺序排列的批量版本视图
     */
    public static BatchVersionsVO versions(List<BatchItemDTO> items, Map<Long, String> versions) {
        return BatchVersionsVO.builder()
                .items(items.stream()
                        .map(item -> {
                            long id = IdUtils.parse(item.getId());
                            return BatchVersionVO.builder()
                                    .id(id)
                                    .revision(versions.get(id))
                                    .build();
                        })
                        .toList())
                .build();
    }
}
