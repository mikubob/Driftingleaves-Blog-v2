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
 * 文件管理查询请求参数对象 - 封装后台文件资源列表的多条件分页筛选条件
 * 继承通用分页查询参数，支持按原始文件名或存储文件名关键词、上传者 ID 与 MIME 类型筛选，适用于后台文件分页查询接口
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

    /**
     * 搜索关键词（匹配原始文件名或存储文件名，长度 1-255 位）
     */
    @Size(min = 1, max = 255)
    private String keyword;

    /**
     * 上传者用户 ID（不带前导零的正整数字符串）
     */
    @Pattern(regexp = "[1-9][0-9]{0,18}", message = "{validation.invalidSelectionRefresh}")
    private String uploaderId;

    /**
     * 文件 MIME 类型（长度 1-100 位）
     */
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
