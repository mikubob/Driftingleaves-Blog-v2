package com.xuan.handle;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.GetObjectRequest;
import com.aliyun.oss.model.OSSObject;
import com.xuan.constant.ContentConstant;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.integration.AliOssClient;
import com.xuan.model.FileContent;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.support.FileStore;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 验证本地和 OSS 文件读取的响应头、字节范围和关闭时机。 */
class FileResponseWriterTest {

    private final OSS oss = mock(OSS.class);
    private final byte[] bytes = new byte[2048];

    /** 验证单区间只请求一次已定位的 OSS 流，与本地文件逐字节一致。 */
    @ParameterizedTest
    @CsvSource({"bytes=0-1023,0,1023", "bytes=1024-,1024,2047", "bytes=-128,1920,2047",
            "bytes=537-854,537,854", "bytes=2000-9999,2000,2047", "bytes=-4096,0,2047"})
    void partial(String header, int start, int end, @TempDir Path directory) throws IOException {
        new Random(42).nextBytes(bytes);
        byte[] expected = Arrays.copyOfRange(bytes, start, end + 1);
        ByteArrayInputStream input = spy(new ByteArrayInputStream(expected));
        when(oss.getObject(any(GetObjectRequest.class))).thenAnswer(call -> {
            GetObjectRequest request = call.getArgument(0);
            assertArrayEquals(new long[]{start, end}, request.getRange());
            OSSObject object = new OSSObject();
            object.setObjectContent(input);
            return object;
        });

        MockHttpServletResponse response = read(remote(), header);
        assertEquals(206, response.getStatus());
        assertEquals("bytes " + start + "-" + end + "/2048", response.getHeader("Content-Range"));
        assertEquals(expected.length, response.getContentLengthLong());
        assertEquals("bytes", response.getHeader("Accept-Ranges"));
        assertNull(response.getHeader("X-Accel-Buffering"));
        assertArrayEquals(expected, response.getContentAsByteArray());
        verify(input).close();
        verify(oss).getObject(any(GetObjectRequest.class));
        verifyNoMoreInteractions(oss);

        FileContent local = FileContent.builder().name("test.mp3").mimeType("audio/mpeg")
                .sizeBytes(bytes.length).localPath(Files.write(directory.resolve("test.mp3"), bytes)).build();
        assertArrayEquals(expected, read(local, header).getContentAsByteArray());
    }

    /** 验证未指定范围、格式错误及多区间时完整返回 UTF-8 歌词。 */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"bytes=bad", "bytes=4-1", "bytes=1-2,5-6", "bytes=-"})
    void full(String header) throws IOException {
        FileContent lyrics = new FileContent("test.lrc", "text/plain", bytes.length, null,
                () -> new ByteArrayInputStream(bytes));
        MockHttpServletResponse response = read(lyrics, header);
        assertEquals(200, response.getStatus());
        assertEquals(bytes.length, response.getContentLengthLong());
        assertArrayEquals(bytes, response.getContentAsByteArray());
        assertEquals("UTF-8", response.getCharacterEncoding());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertTrue(response.getHeader("Content-Disposition").startsWith("inline"));
        assertNull(response.getHeader("X-Accel-Buffering"));
        assertNull(response.getHeader("Content-Range"));
    }

    /** 验证无法满足的范围返回空正文，不请求存储。 */
    @ParameterizedTest
    @CsvSource({"bytes=2048-,2048", "bytes=-0,2048", "bytes=0-,0"})
    void unsatisfied(String header, long size) throws IOException {
        FileContent file = remote();
        file.setSizeBytes(size);
        MockHttpServletResponse response = read(file, header);
        assertEquals(416, response.getStatus());
        assertEquals("bytes */" + size, response.getHeader("Content-Range"));
        assertEquals(0, response.getContentAsByteArray().length);
        verifyNoMoreInteractions(oss);
    }

    /** 验证完整和分段读取缺失对象时仍可返回 503。 */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "bytes=100-")
    void missing(String header) {
        OSSException missing = mock(OSSException.class);
        when(missing.getErrorCode()).thenReturn("NoSuchKey");
        when(oss.getObject(any(GetObjectRequest.class))).thenThrow(missing);
        FileContent file = remote();
        MockHttpServletResponse response = new MockHttpServletResponse();
        BusinessException failure = assertThrows(BusinessException.class,
                () -> FileResponseWriter.inline(file, request(header), response));
        assertEquals(503, failure.getStatus());
        assertFalse(response.isCommitted());
        assertNull(response.getHeader("Content-Disposition"));
    }

    /** 验证完整音频按 64 KiB 读取，末次只取剩余字节。 */
    @Test
    void audioBuffer() throws IOException {
        byte[] audio = new byte[65539];
        new Random(42).nextBytes(audio);
        ByteArrayInputStream input = spy(new ByteArrayInputStream(audio));
        FileContent file = new FileContent("test.mp3", "audio/mpeg", audio.length, null, () -> input);
        MockHttpServletResponse response = read(file, null);
        assertEquals(200, response.getStatus());
        assertNull(response.getHeader("X-Accel-Buffering"));
        assertArrayEquals(audio, response.getContentAsByteArray());
        verify(input).read(any(byte[].class), eq(0), eq(65536));
        verify(input).read(any(byte[].class), eq(0), eq(3));
        verify(input).close();
    }

    /** 验证写出中断时关闭完整流。 */
    @Test
    void disconnected() throws IOException {
        ByteArrayInputStream input = spy(new ByteArrayInputStream(bytes));
        FileContent image = new FileContent("test.png", "image/png", bytes.length, null, () -> input);
        var response = mock(HttpServletResponse.class);
        when(response.getOutputStream()).thenThrow(new IOException("客户端断开"));
        assertThrows(IOException.class, () -> FileResponseWriter.inline(image, request(null), response));
        verify(input).close();
    }

    /** 创建指向测试 SDK 的真实存储读取入口。 */
    private FileContent remote() {
        AliOssProperties properties = new AliOssProperties();
        properties.setEndpoint("https://oss.example.com");
        properties.setRegion("test");
        properties.setBucket("test");
        properties.setAccessKeyId("test");
        properties.setAccessKeySecret("test");
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("oss", new AliOssClient(oss, properties));
        FileStore store = new FileStore(new FileProperties(), properties, beans.getBeanProvider(AliOssClient.class));
        BlogFile file = new BlogFile();
        file.setStorageType(ContentConstant.STORAGE_OSS);
        file.setBucket(properties.getBucket());
        file.setObjectKey(properties.getKeyPrefix() + "audio/test.mp3");
        file.setMimeType("audio/mpeg");
        file.setSizeBytes(BigInteger.valueOf(bytes.length));
        return store.open(file, "test.mp3");
    }

    /** 执行文件读取并保留实际输出。 */
    private MockHttpServletResponse read(FileContent file, String header) throws IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FileResponseWriter.inline(file, request(header), response);
        return response;
    }

    /** 创建带可选范围的请求。 */
    private MockHttpServletRequest request(String header) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/content");
        if (header != null) {
            request.addHeader("Range", header);
        }
        return request;
    }
}
