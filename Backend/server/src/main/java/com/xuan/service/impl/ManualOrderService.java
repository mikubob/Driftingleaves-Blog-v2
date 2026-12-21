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

/** 查询和保存手动排序，由各业务入口负责权限、事务和缓存。 */
@Service
@RequiredArgsConstructor
public class ManualOrderService {
    private static final int UPDATE_BATCH_SIZE = 500;

    private final ManualOrderMapper mapper;

    /** 读取指定范围的完整顺序。 */
    public List<ManualOrderVO> snapshot(ManualOrderScope scope, Long parentId) {
        return mapper.list(scope, parentId);
    }

    /** 查询当前排序范围并校验完整的 ID 集合。 */
    public void save(ManualOrderScope scope, Long parentId, List<String> orderedIds) {
        List<ManualOrderVO> rows = mapper.list(scope, parentId);

        // 每个 ID 只能移除一次，拒绝重复、遗漏和跨范围的记录。
        if (orderedIds.size() != rows.size()) {
            throw invalidOrder();
        }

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
        if (!moved) {
            return;
        }

        // 仅在顺序改变时分批写入有变化的排序值，沿用调用方事务。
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

    /** 对无效排序统一返回参数错误。 */
    private BusinessException invalidOrder() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INCOMPLETE_ORDER);
    }
}
