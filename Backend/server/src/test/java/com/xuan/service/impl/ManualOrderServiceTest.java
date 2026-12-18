package com.xuan.service.impl;

import com.xuan.exception.BusinessException;
import com.xuan.mapper.ManualOrderMapper;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.service.ManualOrderService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.xuan.mapper.ManualOrderScope.MENU;
import static com.xuan.mapper.ManualOrderScope.SKILL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证手动排序的版本、父级范围与保存结果。 */
class ManualOrderServiceTest {
    private static final List<ManualOrderRow> ROWS = List.of(
            new ManualOrderRow(101L, "Java", 0),
            new ManualOrderRow(102L, "Redis", 0),
            new ManualOrderRow(103L, "Docker", 30));

    private final ManualOrderMapper mapper = mock(ManualOrderMapper.class);
    private final ManualOrderService service = new ManualOrderService(mapper);

    @Test
    void savesNewOrderDespiteDuplicateExistingValues() {
        String revision = readRevision(SKILL, null);
        when(mapper.list(SKILL, null, true)).thenReturn(ROWS);

        service.save(SKILL, null, List.of("102", "103", "101"), revision, () -> { });

        verify(mapper).updateOrder(SKILL, Map.of(103L, 1, 101L, 2));
    }

    @Test
    void preservesExistingRankValuesWhenOrderDidNotChange() {
        String revision = readRevision(SKILL, null);
        when(mapper.list(SKILL, null, true)).thenReturn(ROWS);

        service.save(SKILL, null, List.of("101", "102", "103"), revision, () -> { });

        verify(mapper, never()).updateOrder(eq(SKILL), anyMap());
    }

    @Test
    void rejectsStaleVersionAfterAnInsertion() {
        String revision = readRevision(SKILL, null);
        when(mapper.list(SKILL, null, true)).thenReturn(List.of(
                ROWS.get(0), ROWS.get(1), ROWS.get(2), new ManualOrderRow(104L, "Kafka", 99)));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.save(SKILL, null, List.of("103", "101", "102"), revision, () -> { }));

        assertEquals(412, failure.getStatus());
        verify(mapper, never()).updateOrder(eq(SKILL), anyMap());
    }

    @Test
    void rejectsDuplicateAndOutOfScopeMenuIdsBeforeWriting() {
        String revision = readRevision(MENU, 20L);
        when(mapper.list(MENU, 20L, true)).thenReturn(ROWS);

        for (List<String> invalid : List.of(List.of("103", "103", "101"), List.of("103", "999", "101"))) {
            BusinessException failure = assertThrows(BusinessException.class,
                    () -> service.save(MENU, 20L, invalid, revision, () -> { }));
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
        List<ManualOrderRow> roots = actual.snapshot(MENU, null).getValue();
        ResourceVersion<List<ManualOrderRow>> before = actual.snapshot(MENU, parentId);
        List<String> ids = new ArrayList<>(before.getValue().stream().map(row -> row.id().toString()).toList());
        ids.addFirst(ids.removeLast());

        database.transaction().executeWithoutResult(status -> {
            actual.save(MENU, parentId, ids, before.getRevision(), () -> { });
            ResourceVersion<List<ManualOrderRow>> after = actual.snapshot(MENU, parentId);
            assertEquals(ids, after.getValue().stream().map(row -> row.id().toString()).toList());
            assertEquals(0, after.getValue().getFirst().sortOrder());
            assertEquals(roots, actual.snapshot(MENU, null).getValue());
            status.setRollbackOnly();
        });
        assertEquals(before.getValue(), actual.snapshot(MENU, parentId).getValue());
    }

    private String readRevision(ManualOrderScope scope, Long parentId) {
        when(mapper.list(scope, parentId, false)).thenReturn(ROWS);
        return service.snapshot(scope, parentId).getRevision();
    }
}
