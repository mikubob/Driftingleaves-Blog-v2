package com.xuan.mapper;

import com.xuan.enumeration.ManualOrderScope;
import com.xuan.vo.ManualOrderVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * 手动排序数据访问接口 - 定义各资源模块人工排序数据的持久化操作方法
 * 按服务端限定的表和列读取当前排序列表，并在写事务内分批更新发生变化的排序值
 */
public interface ManualOrderMapper {

    /**
     * 查询整个排序范围。
     *
     * @param scope 排序资源类型
     * @param parentId 菜单父级 ID，其他范围传 null
     * @return 当前范围的完整排序记录
     */
    List<ManualOrderVO> list(@Param("scope") ManualOrderScope scope, @Param("parentId") Long parentId);

    /**
     * 仅更新当前范围内排序值有变化的记录。
     *
     * @param scope 排序资源类型
     * @param ranks 记录 ID 与新排序值的映射
     * @return 受影响行数
     */
    int updateOrder(@Param("scope") ManualOrderScope scope, @Param("ranks") Map<Long, Integer> ranks);
}
