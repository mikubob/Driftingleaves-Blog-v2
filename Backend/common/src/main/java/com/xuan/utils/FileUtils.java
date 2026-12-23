package com.xuan.utils;

/**
 * 文件工具类 - 提供扩展名分类映射、MIME 类型解析、体积上限计算与存储对象键校验能力
 * 供本地存储与阿里云 OSS 上传、落库与读取流程复用，确保文件目录分类和允许类型一致。
 */
public final class FileUtils {

    /**
     * 通过公开图片接口访问的图片专用存储目录名
     */
    public static final String PUBLIC_IMAGE_CATEGORY = "publicimage";

    private FileUtils() {
    }

    /**
     * 根据小写扩展名映射对应的文件存储分类目录
     * 未知扩展名统一归类为 other；实际是否允许上传由 mimeType 与内容嗅探另行控制。
     *
     * @param extension 不含点号的小写文件扩展名
     * @return 存储分类目录名称（如 image、audio、lyric、text、other）
     */
    public static String getFileCategory(String extension) {
        return switch (extension) {
            case "jpg", "png", "gif", "bmp", "webp", "jpeg", "svg", "ico", "tiff" -> "image";
            case "mp4", "avi", "mov", "mkv", "wmv", "flv", "webm", "m4v", "3gp" -> "video";
            case "mp3", "wav", "wma", "ogg", "opus", "aac", "flac", "m4a", "ape", "mid", "midi" -> "audio";
            case "lrc", "lrcx", "krc", "qrc", "trc", "ksc" -> "lyric";
            case "txt", "json", "md", "rtf" -> "text";
            case "pdf" -> "pdf";
            case "doc", "docx", "dot", "dotx" -> "word";
            case "xls", "xlsx", "xlt", "xltx" -> "excel";
            case "zip", "rar", "7z", "tar", "gz", "bz2" -> "archive";
            case "ttf", "otf", "woff", "woff2", "eot" -> "font";
            default -> "other";
        };
    }

    /**
     * 根据受支持的小写扩展名获取标准 MIME 类型
     * 上传校验、元数据入库与响应下载复用同一白名单规则，不在白名单内的扩展名返回 null。
     *
     * @param extension 不含点号的小写文件扩展名
     * @return 对应的标准 MIME 类型；不支持的扩展名返回 null
     */
    public static String mimeType(String extension) {
        return switch (extension) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            case "mp3" -> "audio/mpeg";
            case "wav" -> "audio/wav";
            case "m4a" -> "audio/mp4";
            case "aac" -> "audio/aac";
            case "ogg", "opus" -> "audio/ogg";
            case "flac" -> "audio/flac";
            case "lrc", "txt" -> "text/plain";
            case "json" -> "application/json";
            default -> null;
        };
    }

    /**
     * 根据文件扩展名返回单文件允许上传的最大字节数
     * 图片限 10 MiB、音频限 128 MiB、歌词/文本限 1 MiB，不支持的类型返回 0。
     *
     * @param extension 不含点号的小写文件扩展名
     * @return 允许上传的最大字节数；不支持的类型返回 0
     */
    public static int maxBytes(String extension) {
        // 1. 先检查扩展名是否在受支持的 MIME 白名单内
        String mime = mimeType(extension);
        if (mime == null) {
            return 0;
        }
        // 2. 按图片、音频与其余受支持文本（歌词）分别返回体积上限
        if (mime.startsWith("image/")) {
            return 10 * 1024 * 1024;
        }
        return mime.startsWith("audio/") ? 128 * 1024 * 1024 : 1024 * 1024;
    }

    /**
     * 校验完整 OSS 对象键是否归属当前应用前缀且相对键格式合法
     *
     * @param key    完整的 OSS 对象存储键
     * @param prefix 本应用配置的对象键目录前缀
     * @return 长度合法、位于本站前缀下且相对键合规返回 true，否则返回 false
     */
    public static boolean validOssKey(String key, String prefix) {
        return key != null && key.length() <= 512 && key.startsWith(prefix)
                && validObjectKey(key.substring(prefix.length()));
    }

    /**
     * 校验相对文件存储路径键是否符合服务端生成的目录与命名规则
     * 本地存储与 OSS 共用此规则，仅接受“分类目录/随机文件名.受支持扩展名”格式，拒绝客户端任意路径。
     *
     * @param key 不含应用前缀的相对对象键
     * @return 目录、文件名字符集与扩展名归属均合法返回 true，否则返回 false
     */
    public static boolean validObjectKey(String key) {
        // 1. 校验相对对象键整体结构为单级小写目录 + 安全随机文件名 + 小写扩展名
        if (key == null || !key.matches("[a-z]+/[A-Za-z0-9_-]+\\.[a-z0-9]+")) {
            return false;
        }
        // 2. 提取扩展名并核验其与所在目录是否严格匹配
        String extension = key.substring(key.lastIndexOf('.') + 1);
        // 2.1. 公开图片目录仅允许 png/jpg/jpeg/webp 图片扩展名
        if (key.startsWith(PUBLIC_IMAGE_CATEGORY + "/")) {
            return "png".equals(extension) || "jpg".equals(extension)
                    || "jpeg".equals(extension) || "webp".equals(extension);
        }
        // 2.2. 其他目录须属于受支持 MIME 类型且目录名与扩展名分类一致
        return mimeType(extension) != null && key.startsWith(getFileCategory(extension) + "/");
    }
}
