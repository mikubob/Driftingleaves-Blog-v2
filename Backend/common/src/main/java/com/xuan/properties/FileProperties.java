package com.xuan.properties;

import com.xuan.constant.MessageConstant;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 文件存储配置属性类 - 绑定 app.files 前缀的本地存储根目录与站内文件公开来源白名单
 * 仅负责配置读取与来源格式校验，不自动创建磁盘目录也不直接暴露静态资源映射。
 */
@Data
@Validated
@ConfigurationProperties("app.files")
public class FileProperties {

    /**
     * 本地文件存储根目录路径（默认 uploads）
     */
    @NotNull
    private Path localRoot = Path.of("uploads");

    /**
     * 允许识别为本站文件引用的公开访问来源列表（仅包含协议、主机与可选端口）
     */
    @NotNull
    private List<String> publicOrigins = new ArrayList<>();

    /**
     * 校验公开来源白名单格式是否合法
     * 列表中每项都必须是明确的 HTTP/HTTPS Origin，不允许携带路径、用户信息、查询串或锚点。
     *
     * @return 全部配置项均符合 HTTP(S) Origin 规范返回 true，否则返回 false
     */
    @AssertTrue(message = MessageConstant.INVALID_FILE_PUBLIC_ORIGINS)
    public boolean isOriginsValid() {
        // 1. 列表为空对象直接判定无效
        if (publicOrigins == null) {
            return false;
        }
        // 2. 逐项解析 URI 并校验协议、主机与禁止附加段
        for (String value : publicOrigins) {
            if (value == null) {
                return false;
            }
            try {
                URI uri = URI.create(value);
                if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                        || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                        || uri.getRawFragment() != null || !uri.getPath().isEmpty()) {
                    return false;
                }
            } catch (IllegalArgumentException exception) {
                return false;
            }
        }
        return true;
    }
}
