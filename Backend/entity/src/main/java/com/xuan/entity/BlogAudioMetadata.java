package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 保存原音频最近一次解析结果，派生文件由引用表保护。 */
@Data
@TableName("blog_audio_metadata")
public class BlogAudioMetadata {

    @TableId(type = IdType.INPUT)
    private Long audioFileId;
    private String title;
    private String artist;
    private String album;
    private Long durationMs;
    private Long coverFileId;
    private Long lyricFileId;
    private String lyricType;
    private String parseStatus;
    private String parserVersion;
    private String errorCode;
    private LocalDateTime parsedAt;
}
