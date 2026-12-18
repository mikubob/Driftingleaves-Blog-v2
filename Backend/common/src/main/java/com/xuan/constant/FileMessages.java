package com.xuan.constant;

/** 提供文件校验和存储提示。 */
public final class FileMessages {

    public static final String INVALID_OSS_UPLOAD = "无法上传此文件，请确认文件非空且格式受支持；图片限10 MiB、音频限128 MiB、歌词限1 MiB。";
    public static final String FILE_NOT_FOUND = "文件不存在";
    public static final String INVALID_OBJECT_KEY = "文件地址无效，请从本站文件列表重新选择。";
    public static final String OBJECT_STORAGE_UNAVAILABLE = "文件存储暂不可用，请稍后重试。";
    public static final String INVALID_ATTACHMENT_URL = "附件地址无效，请从本站文件列表重新选择，不要填写存储直链或修改附件地址。";
    public static final String INVALID_FILE_PUBLIC_ORIGINS = "文件来源地址须以 http:// 或 https:// 开头，只填写主机和可选端口。";
    public static final String INVALID_IMAGE_OUTPUT_FORMAT = "图片输出格式仅支持 webp、png 或 jpeg";
    public static final String INVALID_MOBILE_IMAGE_USAGE = "请选择正文插图或文章封面用途。";
    public static final String UPLOAD_TOO_LARGE = "上传内容过大：图片限 10 MiB、音频限 128 MiB、歌词限 1 MiB。请缩小文件后重试。";
    public static final String UNREADABLE_UPLOAD = "未能读取上传文件，请重新选择文件后上传。";
    public static final String FILE_STORAGE_CONFLICT = "文件存储记录已存在，请重新选择文件上传。";
    public static final String UPLOAD_REQUEST_TOO_LARGE = "单次上传不能超过129 MiB，请缩小文件后重试。";
    public static final String INVALID_UPLOAD_REQUEST = "文件请求无效，请刷新页面后重试；上传时请每次选择一个文件。";
    public static final String UNRECOGNIZED_CONTENT = "文件内容无法识别，请确认文件未损坏且与扩展名一致，重新选择后上传。";
    public static final String INVALID_UPLOAD_USAGE = "上传用途无效或与文件类型不符。";
    public static final String INVALID_MUSIC_FILE_URL = "音乐文件地址无效，请从本站文件列表重新选择，或填写有效的外部 HTTP(S) 地址。";
    public static final String REFERENCED_FILE_NOT_ACCESSIBLE = "所选文件不存在或当前账号无权访问，请重新选择。";
    public static final String INVALID_FILENAME_OR_EMPTY_FILE = "文件不能为空，文件名须为 1 至 255 个字符，请重新选择文件。";
    public static final String UNSUPPORTED_FILE_TYPE = "不支持此文件类型，请选择 PNG/JPEG/WebP 图片、MP3/WAV/OGG/FLAC/M4A/AAC/OPUS 音频或 LRC/JSON/TXT 歌词。";
    public static final String PNG_OR_JPEG_REQUIRED = "请选择 PNG 或 JPEG 图片。";
    public static final String FILE_IN_USE = "此文件仍被站内内容使用，请先移除相关引用。";
    public static final String FILE_TOO_LARGE = "图片不能超过 10 MiB，音频不能超过 128 MiB，歌词不能超过 1 MiB。";
    public static final String FILE_OR_REFERENCE_NOT_FOUND = "文件或引用内容不存在";
    public static final String FILE_STORAGE_UNAVAILABLE = "文件存储暂不可用";
    public static final String FILE_SERVICE_UNAVAILABLE = "文件服务暂不可用";
    public static final String FILE_CLEANUP_FAILED = "文件清理失败";
    public static final String MUSIC_TITLE_REQUIRED = "音频没有可用标题，请手动填写并选择覆盖标题。";
    public static final String MUSIC_FILE_TYPE_MISMATCH = "所选文件与音频或歌词格式不符，请重新选择。";
    public static final String REFERENCED_FILE_STORAGE_UNAVAILABLE = "暂时无法读取所选文件，请稍后重试。";

    private FileMessages() {
    }
}
