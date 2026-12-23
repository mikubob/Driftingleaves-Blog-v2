package com.xuan.utils;

import com.xuan.properties.ImageProperties;
import net.coobird.thumbnailator.Thumbnails;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;

/**
 * 图片压缩转码工具类 - 基于已解码原图执行等比缩放、目标格式转码与自适应体积压缩
 * 直接复用业务层已解码的 BufferedImage，避免重复解码及多轮有损编码造成的画质劣化。
 */
public final class ImageCompressUtils {

    private ImageCompressUtils() {
    }

    /**
     * 按配置对上传图片执行缩放、格式转码与体积控制压缩
     * 启用后统一转为配置输出格式（默认 webp），若首次编码仍超出目标体积，则在 [0.3, 初始质量] 区间内二分搜索最高达标质量。
     *
     * @param original   原始上传图片字节数组
     * @param image      已完成解码的原始图片对象
     * @param extension  原图不含点号的小写扩展名
     * @param properties 图片压缩与转码配置属性
     * @return 压缩转码后的最终图片字节数组（未启用或同格式未缩放且变大时返回原字节）
     * @throws IOException 图片编码或写入内存流失败时抛出
     */
    public static byte[] compress(byte[] original, BufferedImage image, String extension,
            ImageProperties properties) throws IOException {
        // 1. 压缩开关未开启时直接返回原图字节
        if (!properties.isEnabled()) {
            return original;
        }

        // 2. 按最长边上限计算等比缩放比例与目标字节上限
        String outputFormat = properties.getOutputFormat().toLowerCase(Locale.ROOT);
        long targetBytes = properties.getMaxSizeKb() * 1024L;
        int longest = Math.max(image.getWidth(), image.getHeight());
        double scale = longest > properties.getMaxDimension()
                ? (double) properties.getMaxDimension() / longest : 1.0;

        // 3. 按初始质量执行首次编码，对支持有损压缩且超限的结果二分寻找最高达标质量
        float initialQuality = (float) properties.getQuality();
        byte[] result = encode(image, scale, outputFormat, initialQuality);
        boolean supportsLossy = "webp".equals(outputFormat) || "jpeg".equals(outputFormat);
        if (supportsLossy && result.length > targetBytes && initialQuality > 0.3f) {
            // 3.1. 先试探最低质量 0.3：仍超限时直接取较小结果，否则在 [0.3, initialQuality] 二分逼近
            float low = 0.3f;
            float high = initialQuality;
            byte[] lowest = encode(image, scale, outputFormat, low);
            if (lowest.length > targetBytes) {
                if (lowest.length < result.length) {
                    result = lowest;
                }
            } else {
                result = lowest;
                // 3.2. 最多执行 5 轮二分查找，兼顾压缩体积与编码耗时
                for (int step = 0; step < 5 && (high - low) >= 0.04f; step++) {
                    float mid = (low + high) / 2.0f;
                    byte[] candidate = encode(image, scale, outputFormat, mid);
                    if (candidate.length <= targetBytes) {
                        result = candidate;
                        low = mid;
                    } else {
                        high = mid;
                    }
                }
            }
        }

        // 4. 若输入本来就是目标格式且未触发缩放，且转码结果未缩小体积，则保留原始字节
        boolean sameFormat = outputFormat.equals(extension)
                || ("jpeg".equals(outputFormat) && "jpg".equals(extension));
        if (sameFormat && scale == 1.0 && result.length >= original.length) {
            return original;
        }
        return result;
    }

    /**
     * 使用 Thumbnailator 将图片按指定缩放比、输出格式与质量编码到内存字节数组
     * 显式指定标准 RGB/ARGB 色彩空间以防止 WebP 编码出现偏色或透明通道异常。
     *
     * @param image        已解码原图
     * @param scale        等比缩放系数
     * @param outputFormat 目标输出格式（webp、png 或 jpeg）
     * @param quality      编码质量系数（0.3 至 1.0）
     * @return 编码后的图片字节数组
     * @throws IOException 编码输出失败时抛出
     */
    private static byte[] encode(BufferedImage image, double scale, String outputFormat,
            float quality) throws IOException {
        int imageType = ("png".equals(outputFormat) || "webp".equals(outputFormat))
                ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Thumbnails.of(image)
                    .scale(scale)
                    .imageType(imageType)
                    .outputFormat(outputFormat)
                    .outputQuality(quality)
                    .toOutputStream(output);
            return output.toByteArray();
        }
    }
}
