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

    /**
     * 读取指定范围的完整顺序及版本。
     *
     * @param scope 排序资源类型
     * @param parentId 菜单父级 ID，其他范围传 null
     * @return 完整顺序及排序版本
     */
    public ResourceVersion<List<ManualOrderRow>> snapshot(ManualOrderScope scope, Long parentId) {
        List<ManualOrderRow> rows = mapper.list(scope, parentId, false);
        return new ResourceVersion<>(rows, revision(scope, parentId, rows));
    }

    /**
     * 锁住排序范围后重新查权限和版本，避免覆盖同时提交的排序。
     *
     * @param scope 排序资源类型
     * @param parentId 菜单父级 ID，其他范围传 null
     * @param orderedIds 按新顺序排列的完整 ID 列表
     * @param suppliedRevision 客户端提交的排序版本
     * @param checkPermission 等锁后复核修改权限的回调
     */
    public void save(ManualOrderScope scope, Long parentId, List<String> orderedIds, String suppliedRevision,
                     Runnable checkPermission) {
        // 1. 锁定整个排序范围，等锁后复核权限，再检查快照版本。
        List<ManualOrderRow> rows = mapper.list(scope, parentId, true);
        checkPermission.run();
        RevisionUtils.check(revision(scope, parentId, rows), suppliedRevision, RequestMessages.ORDER_CHANGED);

        // 2. 每个 ID 只能移除一次，拒绝重复、遗漏和跨范围的记录。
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

        // 3. 仅在顺序改变时分批写入有变化的排序值，沿用调用方事务。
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
     * 按原顺序拼接范围、父级、记录 ID 和排序值，展示名不参与版本计算。
     *
     * @param scope 排序资源类型
     * @param parentId 菜单父级 ID，其他范围传 null
     * @param rows 按当前顺序读取的记录
     * @return 带双引号的业务版本
     */
    private String revision(ManualOrderScope scope, Long parentId, List<ManualOrderRow> rows) {
        StringBuilder value = new StringBuilder().append(scope).append(':').append(parentId).append(';');
        for (ManualOrderRow row : rows) {
            value.append(row.id()).append(':').append(row.sortOrder()).append(';');
        }
        return RevisionUtils.formatDigest(value.toString());
    }

    /**
     * 对无效排序统一返回参数错误。
     *
     * @return 排序范围校验异常
     */
    private BusinessException invalidOrder() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, RequestMessages.INCOMPLETE_ORDER);
    }
}
