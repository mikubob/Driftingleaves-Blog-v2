package com.xuan.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** 查询手机工作台的浏览量。 */
@Mapper
public interface MobileStatisticsMapper {

    /**
     * 统计 UTC 时间范围内的浏览量，包含起点、不包含终点。
     *
     * @param begin UTC 起始时间，含该时刻
     * @param end UTC 结束时间，不含该时刻，为空时不限上界
     * @param site 站点编码，为空时统计所有站点
     * @return 十进制字符串形式的浏览量
     */
    String pageViewCount(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site);
}
