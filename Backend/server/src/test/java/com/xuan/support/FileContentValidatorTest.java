package com.xuan.support;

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
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 用 FFmpeg 生成的短静音和带音轨的黑色视频检查上传格式。 */
class FileContentValidatorTest {

    private static final Path AUDIO = Path.of("src/test/resources/audio");

    private final FileContentValidator policy = new FileContentValidator(JsonMapper.builder().build());

    @TempDir
    Path directory;

    /** 在真实静音样本中写入标签，再改回上传临时文件后缀。 */
    @Test
    void extractsEmbeddedTags() throws Exception {
        ImageProperties images = new ImageProperties();
        images.setEnabled(false);
        AudioMetadataExtractor extractor = new AudioMetadataExtractor(policy, images);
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
            validate(upload, extension);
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
        var result = new AudioMetadataExtractor(policy, new ImageProperties()).extract(path, "flac");
        assertEquals("PARTIAL", result.metadata().getParseStatus());
        assertEquals("INVALID_TAG", result.metadata().getErrorCode());
        assertEquals("秋日", result.metadata().getTitle());
        assertNull(result.metadata().getAlbum());
    }

    /** 无标签、不支持和读取失败分别返回状态，不把音频头时长当成标签。 */
    @Test
    void handlesMissingTags() throws IOException {
        AudioMetadataExtractor extractor = new AudioMetadataExtractor(policy, new ImageProperties());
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
    void acceptsAudioSamples() throws IOException {
        for (String extension : List.of("mp3", "wav", "ogg", "flac", "m4a", "aac", "opus")) {
            validate(AUDIO.resolve("silent." + extension), extension);
        }
        validate(AUDIO.resolve("silent.opus"), "ogg");
        assertThrows(BusinessException.class, () -> validate(AUDIO.resolve("silent.ogg"), "opus"));
        assertThrows(BusinessException.class, () -> validate(AUDIO.resolve("silent.mp3"), "flac"));
    }

    /** 接受带 ID3v2.3 填充的 FLAC，拒绝越界标签、空头和损坏的元数据。 */
    @Test
    void checksFlacMetadata() throws IOException {
        byte[] flac = Files.readAllBytes(AUDIO.resolve("silent.flac"));
        byte[] tagged = ByteBuffer.allocate(20 + flac.length)
                .put(new byte[]{'I', 'D', '3', 3, 0, 0, 0, 0, 0, 10})
                .position(20).put(flac).array();
        validate(Files.write(directory.resolve("tagged.flac"), tagged), "flac");
        tagged[6] = 1;
        reject(tagged, "flac");
        reject(Arrays.copyOf(flac, 42), "flac");
        byte[] invalidRate = flac.clone();
        Arrays.fill(invalidRate, 18, 21, (byte) 0);
        reject(invalidRate, "flac");
        byte[] wrongChannels = flac.clone();
        wrongChannels[20] ^= 2;
        reject(wrongChannels, "flac");
        byte[] invalidDepth = flac.clone();
        invalidDepth[20] &= 0xfe;
        invalidDepth[21] &= 0x0f;
        reject(invalidDepth, "flac");
        flac[43] = 127;
        reject(flac, "flac");
    }

    /** 拒绝截断的末帧、保留采样率和无负载的 ADTS 帧。 */
    @Test
    void checksAdtsFrames() throws IOException {
        byte[] bytes = Files.readAllBytes(AUDIO.resolve("silent.aac"));
        reject(Arrays.copyOf(bytes, bytes.length - 1), "aac");
        byte[] reserved = bytes.clone();
        reserved[2] |= 0x3c;
        reject(reserved, "aac");
        bytes[4] = 0;
        bytes[5] = (byte) 0xe0;
        reject(bytes, "aac");
    }

    /** 即使含音轨也拒绝视频，并检查尾部截断与超长盒子。 */
    @Test
    void checksM4aTracksAndLengths() throws IOException {
        assertThrows(BusinessException.class, () -> validate(AUDIO.resolve("video.mp4"), "m4a"));
        byte[] bytes = Files.readAllBytes(AUDIO.resolve("silent.m4a"));
        reject(Arrays.copyOf(bytes, bytes.length - 1), "m4a");
        ByteBuffer.wrap(bytes).putInt(1).putLong(8, Long.MAX_VALUE);
        reject(bytes, "m4a");
    }

    /** 按上传时的实际文件大小校验。 */
    private void validate(Path file, String extension) throws IOException {
        policy.validateAudio(file, Files.size(file), extension);
    }

    /** 确认畸形文件返回业务错误。 */
    private void reject(byte[] bytes, String extension) throws IOException {
        Path file = Files.write(directory.resolve("invalid." + extension), bytes);
        assertThrows(BusinessException.class, () -> validate(file, extension));
    }
}
