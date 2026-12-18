package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 创建和修改共用资料字段，可空字段用null清空；状态不随资料修改。
 */
@Data
@SuperBuilder
@NoArgsConstructor
public class MusicWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final List<String> FIELDS = List.of("TITLE", "ARTIST", "ALBUM", "DURATION", "COVER", "LYRIC");

    @TextLength(min = 1, max = 200)
    private String album;

    private List<String> overrideFields;

    // 标题
    @NotNull
    @TextLength(min = 1, max = 200)
    private String title;

    // 歌手
    @TextLength(min = 1, max = 200)
    private String artist;

    // 时长（秒）
    @DecimalMin("0")
    @DecimalMax("4294967295")
    @Digits(integer = 10, fraction = 0)
    private BigDecimal durationSeconds;

    // 封面图URL
    @TextLength(min = 1, max = 2048)
    private String coverUrl;

    // 音频URL
    @NotNull
    @TextLength(min = 1, max = 2048)
    private String audioUrl;

    // 歌词URL
    @TextLength(min = 1, max = 2048)
    private String lyricUrl;

    // 歌词类型
    @Pattern(regexp = "lrc|json|txt", message = "{validation.lyricFormat}")
    private String lyricType;

    // 排序权重
    @NotNull
    private Integer sortOrder;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /** 记录专辑是否传入，兼容没有专辑字段的旧表单。 */
    public void setAlbum(String value) {
        present.add("album");
        album = value == null ? null : value.strip();
    }

    /** 区分省略覆盖项、传空数组和非法的显式 null。 */
    public void setOverrideFields(List<String> value) {
        present.add("overrideFields");
        overrideFields = value;
    }

    /** 判断旧表单是否也要替换专辑。 */
    public boolean hasAlbum() {
        return present.contains("album") || album != null;
    }

    public void setTitle(String value) {
        present.add("title");
        title = value == null ? null : value.strip();
    }

    public void setArtist(String value) {
        present.add("artist");
        artist = value == null ? null : value.strip();
    }

    public void setDurationSeconds(BigDecimal value) {
        present.add("durationSeconds");
        durationSeconds = value;
    }

    public void setCoverUrl(String value) {
        present.add("coverUrl");
        coverUrl = value == null ? null : value.strip();
    }

    public void setAudioUrl(String value) {
        present.add("audioUrl");
        audioUrl = value == null ? null : value.strip();
    }

    public void setLyricUrl(String value) {
        present.add("lyricUrl");
        lyricUrl = value == null ? null : value.strip();
    }

    public void setLyricType(String value) {
        present.add("lyricType");
        lyricType = value == null ? null : value.strip();
    }

    public void setSortOrder(Integer value) {
        present.add("sortOrder");
        sortOrder = value;
    }

    /**
     * 创建和替换都必须提供可空字段，防止漏传被当作清空。
     */
    @AssertTrue(message = "{validation.formReopen}")
    public boolean isComplete() {
        if (!present.containsAll(List.of("title", "artist", "durationSeconds", "coverUrl",
                "audioUrl", "lyricUrl", "lyricType", "sortOrder"))) {
            return false;
        }
        if (!present.contains("overrideFields")) {
            return true;
        }
        return hasAlbum() && overrideFields != null && overrideFields.stream().noneMatch(Objects::isNull)
                && FIELDS.containsAll(overrideFields) && new HashSet<>(overrideFields).size() == overrideFields.size();
    }

    /**
     * 歌词地址与类型一起出现；时长只收整数秒。
     */
    @AssertTrue(message = "{validation.lyricAndDuration}")
    public boolean isValidLyrics() {
        return (lyricUrl == null) == (lyricType == null)
                && (durationSeconds == null || durationSeconds.scale() <= 0);
    }
}
