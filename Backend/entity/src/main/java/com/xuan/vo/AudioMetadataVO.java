package com.xuan.vo;

import com.xuan.entity.BlogAudioMetadata;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.function.Function;

/**
 * 音频元数据视图对象 - 用于封装返回给前端的后台音频解析结果与默认曲目数据
 * 包含解析状态、曲目信息、时长及派生封面与歌词地址；时长使用数字输出，文件 ID 按全站规则输出为字符串，适用于后台音频预览与曲目保存场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AudioMetadataVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 原始音频文件 ID（按全站规则输出为字符串）
     */
    private Long audioFileId;

    /**
     * 最近一次解析状态
     */
    private String parseStatus;

    /**
     * 解析器版本
     */
    private String parserVersion;

    /**
     * 解析失败时的错误码
     */
    private String errorCode;

    /**
     * 最近一次解析时间
     */
    private LocalDateTime parsedAt;

    /**
     * 曲名
     */
    private String title;

    /**
     * 演唱者
     */
    private String artist;

    /**
     * 专辑名称
     */
    private String album;

    /**
     * 截取整秒后的音频时长（秒）
     */
    private BigDecimal durationSeconds;

    /**
     * 原始音频时长（毫秒）
     */
    private BigDecimal durationMs;

    /**
     * 解析出的封面文件 ID（按全站规则输出为字符串）
     */
    private Long coverFileId;

    /**
     * 封面访问路径
     */
    private String coverUrl;

    /**
     * 解析出的歌词文件 ID（按全站规则输出为字符串）
     */
    private Long lyricFileId;

    /**
     * 歌词访问路径
     */
    private String lyricUrl;

    /**
     * 歌词格式类型
     */
    private String lyricType;

    /**
     * 统一生成曲目保存和后台预览所用的音频默认值。
     *
     * @param id 原始音频文件 ID
     * @param row 最近一次解析结果，可为空
     * @param cdnUrl 按派生文件 ID 获取 CDN 地址的函数
     * @return 预览和保存共用的音频元数据视图对象
     */
    public static AudioMetadataVO from(Long id, BlogAudioMetadata row, Function<Long, String> cdnUrl) {
        if (row == null) {
            row = new BlogAudioMetadata();
        }
        Long ms = row.getDurationMs();
        return AudioMetadataVO.builder()
                .audioFileId(id)
                .parseStatus(row.getParseStatus())
                .parserVersion(row.getParserVersion())
                .errorCode(row.getErrorCode())
                .parsedAt(row.getParsedAt())
                .title(row.getTitle())
                .artist(row.getArtist())
                .album(row.getAlbum())
                .durationSeconds(ms == null ? null : BigDecimal.valueOf(ms / 1000))
                .durationMs(ms == null ? null : BigDecimal.valueOf(ms))
                .coverFileId(row.getCoverFileId())
                .coverUrl(url(row.getCoverFileId(), cdnUrl))
                .lyricFileId(row.getLyricFileId())
                .lyricUrl(url(row.getLyricFileId(), cdnUrl))
                .lyricType(row.getLyricType())
                .build();
    }

    /**
     * 计算派生文件的访问地址，优先使用文件自身的 CDN 地址，否则回退至公开音乐接口并检查引用。
     *
     * @param id 派生文件 ID
     * @param cdnUrl 按文件 ID 获取 CDN 地址的函数
     * @return 派生文件访问地址，文件 ID 为空时返回 null
     */
    private static String url(Long id, Function<Long, String> cdnUrl) {
        if (id == null) {
            return null;
        }
        String url = cdnUrl.apply(id);
        return url != null ? url : "/api/v1/blog/music/files/" + id + "/content";
    }
}
