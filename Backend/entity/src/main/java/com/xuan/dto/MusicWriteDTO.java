package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 音乐写入请求参数对象 - 用于创建和更新音乐资料的共用请求体
 * 包含标题、歌手、专辑、时长、封面、音频、歌词、排序权重及元数据覆盖项；可空字段显式传 null 表示清空，状态不随资料修改
 */
@Data
@NoArgsConstructor
public class MusicWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 允许手动覆盖的音频元数据字段白名单
     */
    public static final List<String> FIELDS = List.of("TITLE", "ARTIST", "ALBUM", "DURATION", "COVER", "LYRIC");

    /**
     * 专辑名称，长度 1-200 个字符
     */
    @Size(min = 1, max = 200)
    private String album;

    /**
     * 手动指定、无需从音频元数据自动同步的字段名称列表
     */
    private List<String> overrideFields;

    /**
     * 音乐标题，长度 1-200 个字符
     */
    @NotNull
    @Size(min = 1, max = 200)
    private String title;

    /**
     * 歌手名称，长度 1-200 个字符
     */
    @Size(min = 1, max = 200)
    private String artist;

    /**
     * 音频时长（秒），须为非负整数秒
     */
    @DecimalMin("0")
    @DecimalMax("4294967295")
    @Digits(integer = 10, fraction = 0)
    private BigDecimal durationSeconds;

    /**
     * 封面图片地址，长度 1-2048 个字符
     */
    @Size(min = 1, max = 2048)
    private String coverUrl;

    /**
     * 音频文件地址，长度 1-2048 个字符
     */
    @NotNull
    @Size(min = 1, max = 2048)
    private String audioUrl;

    /**
     * 歌词文件地址，长度 1-2048 个字符，须与歌词类型成对提供
     */
    @Size(min = 1, max = 2048)
    private String lyricUrl;

    /**
     * 歌词格式类型（lrc、json 或 txt），须与歌词地址成对提供
     */
    @Pattern(regexp = "lrc|json|txt", message = "{validation.lyricFormat}")
    private String lyricType;

    /**
     * 排序权重
     */
    @NotNull
    private Integer sortOrder;

    /**
     * 请求中显式提交的字段名集合，用于区分漏传与主动传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 区分未传专辑和主动清空。
     *
     * @param value 请求传入的专辑名称
     */
    public void setAlbum(String value) {
        present.add("album");
        album = value == null ? null : value.strip();
    }

    /**
     * 设置标题，去掉首尾空白。
     *
     * @param value 请求传入的标题
     */
    public void setTitle(String value) {
        present.add("title");
        title = value == null ? null : value.strip();
    }

    /**
     * 设置演唱者，去掉首尾空白。
     *
     * @param value 请求传入的演唱者
     */
    public void setArtist(String value) {
        present.add("artist");
        artist = value == null ? null : value.strip();
    }

    /**
     * 设置时长（秒），并记录该字段已提交。
     *
     * @param value 请求传入的时长（秒）
     */
    public void setDurationSeconds(BigDecimal value) {
        present.add("durationSeconds");
        durationSeconds = value;
    }

    /**
     * 设置封面地址，去掉首尾空白。
     *
     * @param value 请求传入的封面地址
     */
    public void setCoverUrl(String value) {
        present.add("coverUrl");
        coverUrl = value == null ? null : value.strip();
    }

    /**
     * 设置音频地址，去掉首尾空白。
     *
     * @param value 请求传入的音频地址
     */
    public void setAudioUrl(String value) {
        present.add("audioUrl");
        audioUrl = value == null ? null : value.strip();
    }

    /**
     * 设置歌词地址，去掉首尾空白。
     *
     * @param value 请求传入的歌词地址
     */
    public void setLyricUrl(String value) {
        present.add("lyricUrl");
        lyricUrl = value == null ? null : value.strip();
    }

    /**
     * 设置歌词格式，去掉首尾空白。
     *
     * @param value 请求传入的歌词格式
     */
    public void setLyricType(String value) {
        present.add("lyricType");
        lyricType = value == null ? null : value.strip();
    }

    /**
     * 设置排序权重，并记录该字段已提交。
     *
     * @param value 请求传入的排序权重
     */
    public void setSortOrder(Integer value) {
        present.add("sortOrder");
        sortOrder = value;
    }

    /**
     * 创建和替换都必须提供可空字段，防止漏传被当作清空。
     *
     * @return 字段是否齐全且覆盖项合法、无重复
     */
    @AssertTrue(message = "{validation.formReopen}")
    public boolean isComplete() {
        return present.containsAll(List.of("title", "artist", "album", "durationSeconds", "coverUrl",
                "audioUrl", "lyricUrl", "lyricType", "sortOrder"))
                && overrideFields != null && overrideFields.stream().noneMatch(Objects::isNull)
                && FIELDS.containsAll(overrideFields) && new HashSet<>(overrideFields).size() == overrideFields.size();
    }

    /**
     * 歌词地址与类型一起出现；时长只收整数秒。
     *
     * @return 歌词字段是否配对且时长为整数秒
     */
    @AssertTrue(message = "{validation.lyricAndDuration}")
    public boolean isValidLyrics() {
        return (lyricUrl == null) == (lyricType == null)
                && (durationSeconds == null || durationSeconds.scale() <= 0);
    }
}
