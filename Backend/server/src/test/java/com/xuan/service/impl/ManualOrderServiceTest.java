package com.xuan.service.impl;

import com.xuan.exception.BusinessException;
import com.xuan.mapper.ManualOrderMapper;
import com.xuan.vo.ManualOrderVO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.xuan.enumeration.ManualOrderScope.MENU;
import static com.xuan.enumeration.ManualOrderScope.SKILL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 手动排序服务测试类 - 验证手动排序服务实现类的核心业务逻辑与边界场景
 * 覆盖重排增量更新、顺序未变化时免写库、缺失或重复及越界 ID 拦截，以及隔离 MySQL 同父级菜单持久化等场景
 */
class ManualOrderServiceTest {
    private static final List<ManualOrderVO> ROWS = List.of(
            new ManualOrderVO(101L, "Java", 0),
            new ManualOrderVO(102L, "Redis", 0),
            new ManualOrderVO(103L, "Docker", 30));

    private final ManualOrderMapper mapper = mock(ManualOrderMapper.class);
    private final ManualOrderService service = new ManualOrderService(mapper);

    /**
     * 验证现有排序值存在重复时，按新顺序重新编号并仅更新发生变化的条目
     */
    @Test
    void savesNewOrderDespiteDuplicateExistingValues() {
        when(mapper.list(SKILL, null)).thenReturn(ROWS);

        service.save(SKILL, null, List.of("102", "103", "101"));

        verify(mapper).updateOrder(SKILL, Map.of(103L, 1, 101L, 2));
    }

    /**
     * 验证提交顺序与当前顺序完全一致时，保留原有排序值且不触发数据库更新
     */
    @Test
    void preservesExistingRankValuesWhenOrderDidNotChange() {
        when(mapper.list(SKILL, null)).thenReturn(ROWS);

        service.save(SKILL, null, List.of("101", "102", "103"));

        verify(mapper, never()).updateOrder(eq(SKILL), anyMap());
    }

    /**
     * 验证数据库中新增条目导致提交列表不完整时，抛出 400 校验异常且不执行写入
     */
    @Test
    void rejectsIncompleteOrderAfterAnInsertion() {
        when(mapper.list(SKILL, null)).thenReturn(List.of(
                ROWS.get(0), ROWS.get(1), ROWS.get(2), new ManualOrderVO(104L, "Kafka", 99)));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.save(SKILL, null, List.of("103", "101", "102")));

        assertEquals(400, failure.getStatus());
        verify(mapper, never()).updateOrder(eq(SKILL), anyMap());
    }

    /**
     * 验证提交列表包含重复 ID 或不属于目标父级范围的菜单 ID 时，写入前直接返回 400
     */
    @Test
    void rejectsDuplicateAndOutOfScopeMenuIdsBeforeWriting() {
        when(mapper.list(MENU, 20L)).thenReturn(ROWS);

        for (List<String> invalid : List.of(List.of("103", "103", "101"), List.of("103", "999", "101"))) {
            BusinessException failure = assertThrows(BusinessException.class,
                    () -> service.save(MENU, 20L, invalid));
            assertEquals(400, failure.getStatus());
        }
        verify(mapper, never()).updateOrder(eq(MENU), anyMap());
    }

    /**
     * 验证在隔离 MySQL 中调整同一父菜单下的子菜单顺序可正常持久化、不影响根菜单，并在事务回滚后恢复原状
     */
    @Test
    void persistsMenuOrderWithinOneParentInMySql() throws Exception {
        // 1. 连接隔离测试库，选取拥有多个子节点的父菜单并构造调整后的排序序列
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        ManualOrderService actual = new ManualOrderService(database.sessions().getMapper(ManualOrderMapper.class));
        Long parentId = database.jdbc().queryForObject("""
                SELECT parent_id FROM sys_menu
                WHERE parent_id IS NOT NULL GROUP BY parent_id HAVING COUNT(*) > 1 LIMIT 1
                """, Long.class);
        List<ManualOrderVO> roots = actual.snapshot(MENU, null);
        List<ManualOrderVO> before = actual.snapshot(MENU, parentId);
        List<String> ids = new ArrayList<>(before.stream().map(row -> row.getId().toString()).toList());
        ids.addFirst(ids.removeLast());

        // 2. 在回滚事务内保存新顺序并验证子菜单重排结果与根菜单未受影响
        database.transaction().executeWithoutResult(status -> {
            actual.save(MENU, parentId, ids);
            List<ManualOrderVO> after = actual.snapshot(MENU, parentId);
            assertEquals(ids, after.stream().map(row -> row.getId().toString()).toList());
            assertEquals(0, after.getFirst().getSortOrder());
            assertEquals(roots, actual.snapshot(MENU, null));
            status.setRollbackOnly();
        });

        // 3. 验证事务回滚后恢复原始菜单顺序
        assertEquals(before, actual.snapshot(MENU, parentId));
    }
}
