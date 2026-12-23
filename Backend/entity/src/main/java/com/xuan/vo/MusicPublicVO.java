package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 公开音乐视图对象 - 用于封装返回给前端的公开曲目播放数据
 * 包含曲目标题、歌手、专辑、时长及播放所需的音频、封面和歌词地址，适用于前台音乐播放器展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MusicPublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 音乐ID
     */
    private Long musicId;

    /**
     * 曲目标题
     */
    private String title;

    /**
     * 歌手名称
     */
    private String artist;

    /**
     * 专辑名称
     */
    private String album;

    /**
     * 曲目时长（秒）
     */
    private BigDecimal durationSeconds;

    /**
     * 封面图URL
     */
    private String coverUrl;

    /**
     * 音频资源URL
     */
    private String audioUrl;

    /**
     * 歌词文件URL
     */
    private String lyricUrl;

    /**
     * 歌词格式类型
     */
    private String lyricType;

    /**
     * 排序权重
     */
    private Integer sortOrder;
}
