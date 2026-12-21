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

/** 用 FFmpeg 生成的短静音和带音轨的黑色视频检查上传格式。 */
class FileUploadUtilsTest {

    private static final Path AUDIO = Path.of("src/test/resources/audio");

    private final FileUploadUtils policy = new FileUploadUtils(JsonMapper.builder().build());

    @TempDir
    Path directory;

    /** 在真实静音样本中写入标签，再改回上传临时文件后缀。 */
    @Test
    void extractsEmbeddedTags() throws Exception {
        ImageProperties images = new ImageProperties();
        images.setEnabled(false);
        AudioMetadataUtils extractor = new AudioMetadataUtils(policy, images);
        Path cover = directory.resolve("cover.png");
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", cover.toFile());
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

    /** 超长专辑不影响其余标签，保留可用字段并报告部分失败。 */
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

    /** 无标签、不支持和读取失败分别返回状态，不把音频头时长当成标签。 */
    @Test
    void handlesMissingTags() throws IOException {
        AudioMetadataUtils extractor = new AudioMetadataUtils(policy, new ImageProperties());
        for (String extension : List.of("aac", "opus")) {
            var result = extractor.extract(AUDIO.resolve("silent." + extension), extension);
            assertEquals("UNSUPPORTED", result.metadata().getParseStatus());
            assertEquals("UNSUPPORTED_FORMAT", result.metadata().getErrorCode());
        }
        assertEquals("UNSUPPORTED", extractor.extract(AUDIO.resolve("silent.opus"), "ogg").metadata().getParseStatus());
        var empty = extractor.extract(AUDIO.resolve("silent.flac"), "flac");
        assertEquals("EMPTY", empty.metadata().getParseStatus());
        assertNull(empty.metadata().getDurationMs());
        var failed = extractor.extract(Files.createFile(directory.resolve("bad.tmp")), "mp3");
        assertEquals("FAILED", failed.metadata().getParseStatus());
        assertEquals("PARSE_FAILED", failed.metadata().getErrorCode());
    }

    /** 验证各格式的真实样本，OGG 允许两种编码，OPUS 只允许 Opus。 */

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
