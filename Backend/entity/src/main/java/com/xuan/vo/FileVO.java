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
 * 后台文件视图对象 - 用于封装返回给前端的后台文件管理资料数据
 * 包含文件基础属性、存储类型、预览地址及 CDN 地址；存储文件名仅取末段，访问地址由 CDN 配置决定，适用于后台文件库列表与详情展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 文件 ID
     */
    private Long fileId;

    /**
     * 上传者用户 ID
     */
    private Long uploaderId;

    /**
     * 原始文件名
     */
    private String originalName;

    /**
     * 存储文件名（仅取路径末段）
     */
    private String storedName;

    /**
     * 文件 MIME 类型
     */
    private String mimeType;

    /**
     * 文件大小（字节）
     */
    private BigInteger sizeBytes;

    /**
     * 存储类型
     */
    private String storageType;

    /**
     * 上传创建时间
     */
    private LocalDateTime createTime;

    /**
     * 固定 CDN 访问地址（本地文件或未配置 CDN 时为空）
     */
    private String url;

    /**
     * 文件预览 URL
     */
    private String previewUrl;

    /**
     * 是否公开图片
     */
    private boolean publicImage;

    /**
     * 文件用途说明
     */
    private String usage;
}
