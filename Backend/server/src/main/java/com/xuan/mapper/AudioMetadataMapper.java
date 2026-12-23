package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xuan.entity.BlogAudioMetadata;
import org.apache.ibatis.annotations.Mapper;

/**
 * 音频元数据数据访问接口 - 定义音频元数据缓存数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，按原音频文件 ID 读写元数据缓存，供调用方在事务内替换缓存和派生附件
 */
@Mapper
public interface AudioMetadataMapper extends BaseMapper<BlogAudioMetadata> {
}
