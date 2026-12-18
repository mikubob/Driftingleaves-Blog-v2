package com.xuan.mapper;

import com.xuan.model.ManualOrderRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 按服务端限定的表和列读取顺序，并在写事务内分批更新排序值。 */
public interface ManualOrderMapper {

    /**
     * 查询整个排序范围，保存时在同一事务中锁住全部记录。
     *
     * @param scope 排序资源类型
     * @param parentId 菜单父级 ID，其他范围传 null
     * @param lock 是否在写事务中加行锁
     * @return 当前范围的完整排序记录
     */
    List<ManualOrderRow> list(@Param("scope") ManualOrderScope scope, @Param("parentId") Long parentId,
                              @Param("lock") boolean lock);

    /**
     * 仅更新锁定范围内排序值有变化的记录。
     *
     * @param scope 排序资源类型
     * @param ranks 记录 ID 与新排序值的映射
     * @return 受影响行数
     */
    int updateOrder(@Param("scope") ManualOrderScope scope, @Param("ranks") Map<Long, Integer> ranks);
}
