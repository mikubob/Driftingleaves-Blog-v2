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

/** 图片压缩与转码配置，开启后将上传图片统一压缩并转码为指定输出格式。 */
@Data
@Validated
@ConfigurationProperties("app.image.compress")
public class ImageProperties {

    private boolean enabled = true;
    @Min(1)
    @Max(10240)
    private int maxSizeKb = 500;

    @DecimalMin("0.3")
    @DecimalMax("1.0")
    private double quality = 0.9;
    @Min(1)
    @Max(10000)
    private int maxDimension = 2560;

    @Pattern(regexp = "(?i)webp|png|jpeg", message = MessageConstant.INVALID_IMAGE_OUTPUT_FORMAT)
    private String outputFormat = "webp";
}
