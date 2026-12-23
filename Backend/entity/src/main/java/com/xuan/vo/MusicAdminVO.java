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

/**
 * 后台音乐视图对象 - 用于封装返回给前端的管理端曲目管理数据
 * 包含曲目基础信息、站内音频文件绑定、覆写字段、媒体资源地址、排序及状态，适用于后台音乐列表与编辑详情场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MusicAdminVO implements Serializable {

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
     * 站内音频文件ID，使用外链时为空
     */
    private Long audioFileId;

    /**
     * 手动指定、无需从音频元数据自动同步的字段列表
     */
    private List<String> overrideFields;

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

    /**
     * 启用状态
     */
    private Integer status;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 从音乐实体转换为后台视图对象（仅复制响应模型声明的字段）
     *
     * @param row 音乐实体对象
     * @return 后台音乐视图对象，入参为空时返回 null
     */
    public static MusicAdminVO from(BlogMusic row) {
        if (row == null) {
            return null;
        }
        MusicAdminVO result = new MusicAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
