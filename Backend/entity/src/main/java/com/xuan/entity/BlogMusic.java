package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 展示曲目的音频来源、封面和歌词，手动覆盖的字段与自动解析结果分开保存。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_music")
public class BlogMusic implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 音乐ID
    @TableId(type = IdType.AUTO)
    private Long musicId;

    // 标题
    private String title;

    // 歌手
    private String artist;

    /** 专辑名称。 */
    private String album;
    /** 站内音频文件 ID，使用外链时为空。 */
    private Long audioFileId;

    /** 数据库保留 SQL NULL，后台始终返回按固定顺序整理的数组。 */
    @JsonIgnore
    @TableField("override_fields")
    private String overrideFieldsJson;

    /** 手动指定、无需从音频元数据同步的字段。 */
    @TableField(exist = false)
    private List<String> overrideFields;

    // 时长（秒）
    private BigDecimal durationSeconds;

    // 封面图URL
    private String coverUrl;

    // 音频URL
    private String audioUrl;

    // 歌词URL
    private String lyricUrl;

    // 歌词类型
    private String lyricType;

    // 排序权重
    private Integer sortOrder;

    // 状态
    private Integer status;

    // 创建时间
    private LocalDateTime createTime;

    // 更新时间
    private LocalDateTime updateTime;

}
