package com.xuan.utils;

import com.xuan.constant.ContentConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.properties.FileProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文件工具类测试类 - 验证 FileUtils 与 FileStorageUtils 的音频类型规范及本地读取大小边界
 * 覆盖音频后缀 MIME 映射、对象键路径前缀校验、各类文件大小上限，以及本地存储恰好 128 MiB 放行与超限拦截等场景
 */
class FileUtilsTest {

    private static final long AUDIO_LIMIT = 128L * 1024 * 1024;

    /**
     * 验证各音频扩展名的 MIME 映射、对象键前缀合法性以及音频/图片/歌词/总请求大小上限
     */
    @Test
    void checksAudioTypes() {
        Map<String, String> types = Map.of("mp3", "audio/mpeg", "wav", "audio/wav", "ogg", "audio/ogg",
                "flac", "audio/flac", "m4a", "audio/mp4", "aac", "audio/aac", "opus", "audio/ogg");
        types.forEach((extension, mime) -> {
            assertEquals(mime, FileUtils.mimeType(extension));
            assertEquals(AUDIO_LIMIT, FileUtils.maxBytes(extension));
            assertTrue(FileUtils.validObjectKey("audio/key." + extension));
            assertFalse(FileUtils.validObjectKey("publicimage/key." + extension));
        });
        assertEquals(0, FileUtils.maxBytes("mp4"));
        assertEquals(10 * 1024 * 1024, FileUtils.maxBytes("png"));
        assertEquals(1024 * 1024, FileUtils.maxBytes("lrc"));
        assertEquals(129L * 1024 * 1024, HttpConstant.MAX_UPLOAD_REQUEST_BYTES);
    }

    /**
     * 验证本地存储打开音频文件时允许恰好 128 MiB，超出 1 字节即抛出业务异常拒绝读取
     *
     * @param root JUnit 提供的临时本地存储根目录
     */
    @Test
    void checksLocalSizeLimit(@TempDir Path root) throws IOException {
        // 1. 初始化指向临时根目录的本地存储工具与音频文件元数据
        FileProperties properties = new FileProperties();
        properties.setLocalRoot(root);
        FileStorageUtils store = new FileStorageUtils(properties, null, null);
        BlogFile file = new BlogFile();
        file.setStorageType(ContentConstant.STORAGE_LOCAL);
        file.setBucket("");
        file.setObjectKey("audio/test.opus");
        file.setMimeType("audio/ogg");
        Files.createDirectory(root.resolve("audio"));

        // 2. 分别构造 128 MiB 与 128 MiB + 1B 的稀疏文件，验证边界放行与超限拒绝
        try (RandomAccessFile audio = new RandomAccessFile(root.resolve(file.getObjectKey()).toFile(), "rw")) {
            audio.setLength(AUDIO_LIMIT);
            file.setSizeBytes(BigInteger.valueOf(AUDIO_LIMIT));
            assertEquals(AUDIO_LIMIT, store.open(file, "test.opus").getSizeBytes());
            audio.setLength(AUDIO_LIMIT + 1);
            file.setSizeBytes(BigInteger.valueOf(AUDIO_LIMIT + 1));
            assertThrows(BusinessException.class, () -> store.open(file, "test.opus"));
        }
    }
}
