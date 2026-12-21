package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigInteger;
import java.time.LocalDateTime;

/**
 * 返回后台文件资料，存储文件名只取末段，访问地址由 CDN 配置决定。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 文件ID
    private Long fileId;

    // 上传者ID
    private Long uploaderId;

    // 原始文件名
    private String originalName;

    // 存储文件名
    private String storedName;

    // MIME类型
    private String mimeType;

    // 文件大小（字节）
    private BigInteger sizeBytes;

    // 存储类型
    private String storageType;

    // 创建时间
    private LocalDateTime createTime;

    /** 固定 CDN 地址，本地文件或未配置 CDN 时为空。 */
    private String url;

    // 预览URL
    private String previewUrl;

    // 是否公开图片
    private boolean publicImage;

    // 使用说明
    private String usage;
}
