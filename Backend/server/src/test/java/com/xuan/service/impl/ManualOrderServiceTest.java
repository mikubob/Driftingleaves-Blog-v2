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

/** 验证手动排序的父级范围与保存结果。 */
class ManualOrderServiceTest {
    private static final List<ManualOrderVO> ROWS = List.of(
            new ManualOrderVO(101L, "Java", 0),
            new ManualOrderVO(102L, "Redis", 0),
            new ManualOrderVO(103L, "Docker", 30));

    private final ManualOrderMapper mapper = mock(ManualOrderMapper.class);
    private final ManualOrderService service = new ManualOrderService(mapper);

    @Test
    void savesNewOrderDespiteDuplicateExistingValues() {
        when(mapper.list(SKILL, null)).thenReturn(ROWS);

        service.save(SKILL, null, List.of("102", "103", "101"));

        verify(mapper).updateOrder(SKILL, Map.of(103L, 1, 101L, 2));
    }

    @Test
    void preservesExistingRankValuesWhenOrderDidNotChange() {
        when(mapper.list(SKILL, null)).thenReturn(ROWS);

        service.save(SKILL, null, List.of("101", "102", "103"));

        verify(mapper, never()).updateOrder(eq(SKILL), anyMap());
    }

    @Test
    void rejectsIncompleteOrderAfterAnInsertion() {
        when(mapper.list(SKILL, null)).thenReturn(List.of(
                ROWS.get(0), ROWS.get(1), ROWS.get(2), new ManualOrderVO(104L, "Kafka", 99)));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.save(SKILL, null, List.of("103", "101", "102")));

        assertEquals(400, failure.getStatus());
        verify(mapper, never()).updateOrder(eq(SKILL), anyMap());
    }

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

    @Test
    void persistsMenuOrderWithinOneParentInMySql() throws Exception {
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

        database.transaction().executeWithoutResult(status -> {
            actual.save(MENU, parentId, ids);
            List<ManualOrderVO> after = actual.snapshot(MENU, parentId);
            assertEquals(ids, after.stream().map(row -> row.getId().toString()).toList());
            assertEquals(0, after.getFirst().getSortOrder());
            assertEquals(roots, actual.snapshot(MENU, null));
            status.setRollbackOnly();
        });
        assertEquals(before, actual.snapshot(MENU, parentId));
    }
}
