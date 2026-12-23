package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigInteger;
import java.time.LocalDateTime;

/**
 * 上传文件实体类 - 表示系统中的上传文件存储与归属元数据信息
 * 映射 blog_file 表，记录文件的存储位置、大小、用途及上传者；读取私有文件前必须先由服务端校验访问权限
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_file")
public class BlogFile implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，文件ID
     */
    @TableId(value = "file_id", type = IdType.AUTO)
    private Long fileId;

    /**
     * 上传者用户ID，关联 sys_user.user_id
     */
    @TableField("uploader_id")
    private Long uploaderId;

    /**
     * 上传时的原始文件名，仅用于界面展示，不作为实际存储路径
     */
    @TableField("original_name")
    private String originalName;

    /**
     * 存储类型，如 local（本地存储）、oss（对象存储）
     */
    @TableField("storage_type")
    private String storageType;

    /**
     * 对象存储桶名称，本地存储时为空字符串
     */
    @TableField("bucket")
    private String bucket;

    /**
     * 服务端生成的存储对象键，避免使用用户原始文件名作为路径
     */
    @TableField("object_key")
    private String objectKey;

    /**
     * 文件 MIME 类型，如 image/png
     */
    @TableField("mime_type")
    private String mimeType;

    /**
     * 上传时指定的业务用途，如 ARTICLE_COVER、AVATAR、SONG、ATTACHMENT 等
     */
    @TableField("upload_usage")
    private String uploadUsage;

    /**
     * 文件大小，单位为字节
     */
    @TableField("size_bytes")
    private BigInteger sizeBytes;

    /**
     * 上传记录创建时间，由数据库自动填充，应用层无需赋值
     */
    @TableField("create_time")
    private LocalDateTime createTime;
}
