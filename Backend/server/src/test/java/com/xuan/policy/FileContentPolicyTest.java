package com.xuan.policy;

import com.xuan.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** 用 FFmpeg 生成的短静音和带音轨的黑色视频检查上传格式。 */
class FileContentPolicyTest {

    private static final Path AUDIO = Path.of("src/test/resources/audio");

    private final FileContentPolicy policy = new FileContentPolicy(JsonMapper.builder().build());

    @TempDir
    Path directory;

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
