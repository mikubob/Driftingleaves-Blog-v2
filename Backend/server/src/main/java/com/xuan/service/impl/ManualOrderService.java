package com.xuan.service.impl;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ManualOrderMapper;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ManualOrderVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 手动排序服务实现类
 * 校验提交的编号是否覆盖当前排序范围，再分批更新顺序，权限和事务由调用方管理。
 */
@Service
@RequiredArgsConstructor
public class ManualOrderService {

    /**
     * 单次批量更新排序值的最大记录条数
     */
    private static final int UPDATE_BATCH_SIZE = 500;

    /**
     * 手动排序数据访问层，用于按范围查询和批量更新排序值
     */
    private final ManualOrderMapper mapper;

    /**
     * 读取指定排序范围内的完整顺序快照
     *
     * @param scope 排序业务范围
     * @param parentId 上级节点 ID，无层级结构的范围传 null
     * @return 当前按顺序排列的排序项列表
     */
    public List<ManualOrderVO> snapshot(ManualOrderScope scope, Long parentId) {
        return mapper.list(scope, parentId);
    }

    /**
     * 校验完整排序 ID 集合并保存新的排序结果
     * 沿用调用方现有事务，仅在顺序实际变化时按批次写入变更记录
     *
     * @param scope 排序业务范围
     * @param parentId 上级节点 ID，无层级结构的范围传 null
     * @param orderedIds 按目标新顺序排列的完整 ID 列表
     */
    public void save(ManualOrderScope scope, Long parentId, List<String> orderedIds) {
        // 1. 查询当前排序范围的全部记录，校验提交数量是否完整匹配
        List<ManualOrderVO> rows = mapper.list(scope, parentId);
        if (orderedIds.size() != rows.size()) {
            throw invalidOrder();
        }

        // 2. 构建现有排序索引，逐项核对目标 ID 集合，拒绝重复、遗漏或跨范围记录并收集变更项
        Map<Long, Integer> currentRanks = new HashMap<>();
        for (ManualOrderVO row : rows) {
            currentRanks.put(row.getId(), row.getSortOrder());
        }
        Map<Long, Integer> changes = new LinkedHashMap<>();
        boolean moved = false;
        for (int index = 0; index < orderedIds.size(); index++) {
            Long id = IdUtils.parse(orderedIds.get(index));
            Integer sortOrder = currentRanks.remove(id);
            if (sortOrder == null) {
                throw invalidOrder();
            }
            if (!id.equals(rows.get(index).getId())) {
                moved = true;
            }
            if (sortOrder != index) {
                changes.put(id, index);
            }
        }

        // 3. 若整体顺序未发生实质移动则直接返回，避免无意义写库
        if (!moved) {
            return;
        }

        // 4. 按批次写入排序值发生变化的记录，沿用调用方事务
        Map<Long, Integer> batch = new LinkedHashMap<>();
        for (Map.Entry<Long, Integer> change : changes.entrySet()) {
            batch.put(change.getKey(), change.getValue());
            if (batch.size() == UPDATE_BATCH_SIZE) {
                mapper.updateOrder(scope, batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            mapper.updateOrder(scope, batch);
        }
    }

    /**
     * 构造无效排序集合的参数校验异常
     *
     * @return 400 参数校验失败业务异常
     */
    private BusinessException invalidOrder() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INCOMPLETE_ORDER);
    }
}
