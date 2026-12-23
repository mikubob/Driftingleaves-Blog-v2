package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xuan.entity.SiteOwnerProfile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 站长资料数据访问接口 - 定义站长个人资料数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供站长基础档案的查询与全量字段替换更新操作
 */
@Mapper
public interface SiteOwnerProfileMapper extends BaseMapper<SiteOwnerProfile> {

    /**
     * 完整替换站长资料，显式写入可空字段以支持清空。
     *
     * @param row 待更新的站长资料实体
     * @return 受影响行数
     */
    int replace(@Param("row") SiteOwnerProfile row);
}
