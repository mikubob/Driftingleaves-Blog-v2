package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xuan.entity.BlogAudioMetadata;
import org.apache.ibatis.annotations.Mapper;

/** 按原音频文件 ID 读写元数据缓存。调用方须先锁定原文件，再替换缓存和派生附件。 */
@Mapper
public interface AudioMetadataMapper extends BaseMapper<BlogAudioMetadata> {
}
