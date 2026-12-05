package com.xuan.mapper.mobile;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** 查询手机工作台的浏览量。 */
@Mapper
public interface MobileStatisticsMapper {

    /** 统计 UTC 时间范围内的浏览量，包含起点、不包含终点。 */
    String pageViewCount(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site);
}
