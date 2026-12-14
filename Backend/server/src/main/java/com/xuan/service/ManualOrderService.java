package com.xuan.service;

import com.xuan.constant.ErrorCode;
import com.xuan.constant.RequestMessages;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ManualOrderMapper;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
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

    public ResourceVersion<List<ManualOrderRow>> snapshot(ManualOrderScope scope, Long parentId) {
        List<ManualOrderRow> rows = mapper.list(scope, parentId, false);
        return new ResourceVersion<>(rows, revision(scope, parentId, rows));
    }

    /** 锁住排序范围后重新查权限和版本，避免覆盖同时提交的排序。 */
    public void save(ManualOrderScope scope, Long parentId, List<String> orderedIds, String suppliedRevision,
                     Runnable checkPermission) {
        List<ManualOrderRow> rows = mapper.list(scope, parentId, true);
        checkPermission.run();
        RevisionUtils.check(revision(scope, parentId, rows), suppliedRevision, RequestMessages.ORDER_CHANGED);
        if (orderedIds.size() != rows.size()) {
            throw invalidOrder();
        }

        Map<Long, Integer> currentRanks = new HashMap<>();
        for (ManualOrderRow row : rows) {
            currentRanks.put(row.id(), row.sortOrder());
        }
        Map<Long, Integer> changes = new LinkedHashMap<>();
        boolean moved = false;
        for (int index = 0; index < orderedIds.size(); index++) {
            Long id = IdUtils.parse(orderedIds.get(index));
            Integer sortOrder = currentRanks.remove(id);
            if (sortOrder == null) {
                throw invalidOrder();
            }
            if (!id.equals(rows.get(index).id())) {
                moved = true;
            }
            if (sortOrder != index) {
                changes.put(id, index);
            }
        }
        if (!moved) {
            return;
        }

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

    private String revision(ManualOrderScope scope, Long parentId, List<ManualOrderRow> rows) {
        StringBuilder value = new StringBuilder().append(scope).append(':').append(parentId).append(';');
        for (ManualOrderRow row : rows) {
            value.append(row.id()).append(':').append(row.sortOrder()).append(';');
        }
        return '"' + TokenUtils.digest(value.toString()) + '"';
    }

    private BusinessException invalidOrder() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, RequestMessages.INCOMPLETE_ORDER);
    }
}
