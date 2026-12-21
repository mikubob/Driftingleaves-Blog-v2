package com.xuan.vo;

import com.xuan.entity.BlogMusic;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 后台音乐。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MusicAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 音乐ID */
    private Long musicId;

    /** 标题 */
    private String title;

    /** 歌手 */
    private String artist;

    /** 专辑名称。 */
    private String album;

    /** 站内音频文件 ID，使用外链时为空。 */
    private Long audioFileId;

    /** 手动指定、无需从音频元数据同步的字段。 */
    private List<String> overrideFields;

    /** 时长（秒） */
    private BigDecimal durationSeconds;

    /** 封面图URL */
    private String coverUrl;

    /** 音频URL */
    private String audioUrl;

    /** 歌词URL */
    private String lyricUrl;

    /** 歌词类型 */
    private String lyricType;

    /** 排序权重 */
    private Integer sortOrder;

    /** 状态 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static MusicAdminVO from(BlogMusic row) {
        if (row == null) {
            return null;
        }
        MusicAdminVO result = new MusicAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
