package com.xuan.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 按原始文件名或存储文件名、上传者和 MIME 筛选文件。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class FileQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 搜索关键词
    @Size(min = 1, max = 255)
    private String keyword;

    // 上传者ID
    @Pattern(regexp = "[1-9][0-9]{0,18}", message = "{validation.invalidSelectionRefresh}")
    private String uploaderId;

    // MIME类型
    @Size(min = 1, max = 100)
    private String mimeType;

    /**
     * 设置搜索关键词，去掉首尾空白。
     *
     * @param keyword 请求传入的搜索关键词
     */
    public void setKeyword(String keyword) {
        this.keyword = keyword == null ? null : keyword.strip();
    }

    /**
     * 设置MIME 类型，去掉首尾空白。
     *
     * @param mimeType 请求传入的MIME 类型
     */
    public void setMimeType(String mimeType) {
        this.mimeType = mimeType == null ? null : mimeType.strip();
    }
}
