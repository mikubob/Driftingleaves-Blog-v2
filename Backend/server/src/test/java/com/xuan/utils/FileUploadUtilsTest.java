package com.xuan.utils;

import com.xuan.exception.BusinessException;
import com.xuan.properties.ImageProperties;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.images.ArtworkFactory;
import org.jaudiotagger.tag.wav.WavTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 文件上传与音频元数据工具测试类 - 验证 FileUploadUtils 与 AudioMetadataUtils 的格式校验及标签提取行为
 * 覆盖多格式音频内嵌标签与封面提取、超长字段部分降级、无标签/不支持/损坏文件状态判定，以及扩展名、MIME、大小上限与内容校验等场景
 */
class FileUploadUtilsTest {

    private static final Path AUDIO = Path.of("src/test/resources/audio");

    private final FileUploadUtils policy = new FileUploadUtils(JsonMapper.builder().build());

    @TempDir
    Path directory;

    /**
     * 验证主流音频格式在改名为临时后缀后仍可准确提取标题、艺人、专辑、歌词、时长与内嵌封面
     */
    @Test
    void extractsEmbeddedTags() throws Exception {
        // 1. 准备关闭压缩的音频元数据提取器与 2x2 PNG 封面图样本
        ImageProperties images = new ImageProperties();
        images.setEnabled(false);
        AudioMetadataUtils extractor = new AudioMetadataUtils(policy, images);
        Path cover = directory.resolve("cover.png");
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", cover.toFile());

        // 2. 向五种静音音频样本写入完整标签并改为 .tmp 后缀，验证提取结果均为 READY 且字段匹配
        for (String extension : List.of("mp3", "flac", "m4a", "ogg", "wav")) {
            Path file = Files.copy(AUDIO.resolve("silent." + extension), directory.resolve("song." + extension));
            AudioFile audio = AudioFileIO.read(file.toFile());
            Tag tag = audio.getTagOrCreateAndSetDefault();
            if (tag instanceof WavTag wav) {
                tag = wav.getID3Tag();
            }
            tag.setField(FieldKey.TITLE, " 秋日 ");
            tag.setField(FieldKey.ARTIST, "林间");
            tag.setField(FieldKey.ALBUM, "四季");
            boolean timed = !"flac".equals(extension);
            tag.setField(FieldKey.LYRICS, timed ? "[00:01.20]秋日" : "秋日");
            tag.setField(ArtworkFactory.createArtworkFromFile(cover.toFile()));
            audio.commit();
            Path upload = Files.move(file, directory.resolve(extension + ".tmp"));
            var result = extractor.extract(upload, extension);
            assertEquals("READY", result.metadata().getParseStatus(), extension);
            assertEquals("秋日", result.metadata().getTitle());
            assertEquals("林间", result.metadata().getArtist());
            assertEquals("四季", result.metadata().getAlbum());
            assertNotNull(result.metadata().getDurationMs());
            assertEquals("png", result.cover().extension());
            assertEquals(timed ? "lrc" : "txt", result.lyric().extension());
        }
    }

    /**
     * 验证专辑名称超过长度上限时仅丢弃非法专辑字段并标记 PARTIAL，其余合法标签正常保留
     */
    @Test
    void skipsOversizedAlbum() throws Exception {
        Path path = Files.copy(AUDIO.resolve("silent.flac"), directory.resolve("long.flac"));
        AudioFile audio = AudioFileIO.read(path.toFile());
        Tag tag = audio.getTagOrCreateAndSetDefault();
        tag.setField(FieldKey.TITLE, "秋日");
        tag.setField(FieldKey.ALBUM, "长".repeat(201));
        audio.commit();
        var result = new AudioMetadataUtils(policy, new ImageProperties()).extract(path, "flac");
        assertEquals("PARTIAL", result.metadata().getParseStatus());
        assertEquals("INVALID_TAG", result.metadata().getErrorCode());
        assertEquals("秋日", result.metadata().getTitle());
        assertNull(result.metadata().getAlbum());
    }

    /**
     * 验证不支持格式、无内嵌标签与空损坏文件分别返回 UNSUPPORTED、EMPTY 与 FAILED 状态
     */
    @Test
    void handlesMissingTags() throws IOException {
        // 1. 验证 AAC/OPUS 及以 OGG 扩展名包装的 Opus 均返回 UNSUPPORTED
        AudioMetadataUtils extractor = new AudioMetadataUtils(policy, new ImageProperties());
        for (String extension : List.of("aac", "opus")) {
            var result = extractor.extract(AUDIO.resolve("silent." + extension), extension);
            assertEquals("UNSUPPORTED", result.metadata().getParseStatus());
            assertEquals("UNSUPPORTED_FORMAT", result.metadata().getErrorCode());
        }
        assertEquals("UNSUPPORTED", extractor.extract(AUDIO.resolve("silent.opus"), "ogg").metadata().getParseStatus());

        // 2. 验证无标签音频返回 EMPTY 且不误填时长，空坏文件返回 FAILED
        var empty = extractor.extract(AUDIO.resolve("silent.flac"), "flac");
        assertEquals("EMPTY", empty.metadata().getParseStatus());
        assertNull(empty.metadata().getDurationMs());
        var failed = extractor.extract(Files.createFile(directory.resolve("bad.tmp")), "mp3");
        assertEquals("FAILED", failed.metadata().getParseStatus());
        assertEquals("PARSE_FAILED", failed.metadata().getErrorCode());
    }

    /**
     * 验证上传策略按扩展名、MIME 类型与用途（公开展示图/通用资源）放行合法组合并拒绝伪装类型
     */
    @Test
    void checksExtensionMimeAndUsage() {
        for (String ext : List.of("mp3", "wav", "ogg", "flac", "m4a", "aac", "opus", "lrc", "json", "txt")) {
            var file = new MockMultipartFile("file", "test." + ext, FileUtils.mimeType(ext), new byte[]{1});
            assertEquals(ext, policy.check(file, false).extension());
            assertThrows(BusinessException.class, () -> policy.check(file, true));
        }
        var wav = new MockMultipartFile("file", "A.WAV", "audio/x-wav", new byte[]{1});
        assertEquals("audio/wav", policy.check(wav, false).mime());
        for (String name : List.of("test.svg", "test.mp3", "test", "test.json")) {
            var file = new MockMultipartFile("file", name, "image/png", new byte[]{1});
            assertEquals(400, assertThrows(BusinessException.class, () -> policy.check(file, false)).getStatus());
        }
    }

    /**
     * 验证超过单文件大小上限返回 413，并拒绝损坏图片字节及非法 JSON/LRC 歌词内容
     */
    @Test
    void rejectsOversizeAndInvalidContent() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn("song.mp3");
        when(file.getSize()).thenReturn(128L * 1024 * 1024 + 1);
        assertEquals(413, assertThrows(BusinessException.class, () -> policy.check(file, false)).getStatus());
        assertThrows(BusinessException.class, () -> policy.validateImage(new byte[]{1}, "jpg"));
        assertThrows(BusinessException.class, () -> policy.validateLyrics("[]".getBytes(), "json"));
        assertThrows(BusinessException.class, () -> policy.validateLyrics("bad".getBytes(), "lrc"));
    }
}
