package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xuan.entity.BlogAudioMetadata;
import org.apache.ibatis.annotations.Mapper;

/** 按原音频id读写缓存，替换前由调用方锁住原文件。 */
@Mapper
public interface AudioMetadataMapper extends BaseMapper<BlogAudioMetadata> {
}
