package com.xuan.properties;

import com.xuan.constant.MessageConstant;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 图片压缩配置属性类 - 绑定 app.image.compress 前缀的上传图片压缩与转码参数
 * 开启后将符合条件的上传图片按目标体积、尺寸与编码质量统一压缩并转码为指定输出格式。
 */
@Data
@Validated
@ConfigurationProperties("app.image.compress")
public class ImageProperties {

    /**
     * 是否开启上传图片自动压缩与转码
     */
    private boolean enabled = true;

    /**
     * 触发压缩的目标文件体积阈值，单位为 KB（允许范围 1 至 10240，默认 500）
     */
    @Min(1)
    @Max(10240)
    private int maxSizeKb = 500;

    /**
     * 图片有损压缩初始编码质量（允许范围 0.3 至 1.0，默认 0.9）
     */
    @DecimalMin("0.3")
    @DecimalMax("1.0")
    private double quality = 0.9;

    /**
     * 图片最长边像素上限（允许范围 1 至 10000，默认 2560）
     */
    @Min(1)
    @Max(10000)
    private int maxDimension = 2560;

    /**
     * 压缩转码后的目标图片格式（仅支持 webp、png 或 jpeg，默认 webp）
     */
    @Pattern(regexp = "(?i)webp|png|jpeg", message = MessageConstant.INVALID_IMAGE_OUTPUT_FORMAT)
    private String outputFormat = "webp";
}
