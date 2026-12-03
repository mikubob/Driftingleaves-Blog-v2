package com.xuan.mapper;

import com.xuan.model.ManualOrderRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

public interface ManualOrderMapper {
    List<ManualOrderRow> list(@Param("scope") ManualOrderScope scope, @Param("parentId") Long parentId,
                              @Param("lock") boolean lock);

    int updateOrder(@Param("scope") ManualOrderScope scope, @Param("ranks") Map<Long, Integer> ranks);
}
