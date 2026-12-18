package com.xuan.utils;

import com.xuan.constant.ContentConstant;
import com.xuan.constant.HttpConstants;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.properties.FileProperties;
import com.xuan.store.FileStore;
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

/** 检查上传和存储共用的音频规则。 */
class FileUtilsTest {

    private static final long AUDIO_LIMIT = 128L * 1024 * 1024;

    /** 检查各后缀的响应类型、对象键和大小上限。 */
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
        assertEquals(129L * 1024 * 1024, HttpConstants.MAX_UPLOAD_REQUEST_BYTES);
    }

    /** 用临时文件验证本地读取允许恰好 128 MiB，超出一字节即拒绝。 */
    @Test
    void checksLocalSizeLimit(@TempDir Path root) throws IOException {
        FileProperties properties = new FileProperties();
        properties.setLocalRoot(root);
        FileStore store = new FileStore(properties, null, null);
        BlogFile file = new BlogFile();
        file.setStorageType(ContentConstant.STORAGE_LOCAL);
        file.setBucket("");
        file.setObjectKey("audio/test.opus");
        file.setMimeType("audio/ogg");
        Files.createDirectory(root.resolve("audio"));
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
