package com.xuan.handler;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.GetObjectRequest;
import com.aliyun.oss.model.OSSObject;
import com.xuan.constant.ContentConstant;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.utils.AliOssUtil;
import com.xuan.utils.FileStorageUtils;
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

/**
 * 文件内容流输出测试类 - 验证 FileContent 在本地存储与 OSS 存储下的响应输出与边界行为
 * 覆盖单区间 206 分片下载、非法或多区间回退 200 全量输出、越界 416 拒绝、对象缺失 503 异常处理、64 KiB 缓冲读取及断连流关闭等场景
 */
class FileContentTest {

    private final OSS oss = mock(OSS.class);
    private final byte[] bytes = new byte[2048];

    /**
     * 验证合法单区间 Range 请求仅拉取一次精准定位的 OSS 分片流，并与本地文件分段输出逐字节一致
     *
     * @param header    HTTP Range 请求头
     * @param start     预期起始字节偏移
     * @param end       预期结束字节偏移
     * @param directory JUnit 临时目录
     */
    @ParameterizedTest
    @CsvSource({"bytes=0-1023,0,1023", "bytes=1024-,1024,2047", "bytes=-128,1920,2047",
            "bytes=537-854,537,854", "bytes=2000-9999,2000,2047", "bytes=-4096,0,2047"})
    void partial(String header, int start, int end, @TempDir Path directory) throws IOException {
        // 1. 生成确定性字节样本并模拟 OSS 按预期字节区间返回输入流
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

        // 2. 验证 OSS 远程文件返回 206 响应头、准确分片内容并及时关闭输入流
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

        // 3. 验证本地文件以相同 Range 请求返回完全一致的字节片段
        FileContent local = FileContent.builder().name("test.mp3").mimeType("audio/mpeg")
                .sizeBytes(bytes.length).localPath(Files.write(directory.resolve("test.mp3"), bytes)).build();
        assertArrayEquals(expected, read(local, header).getContentAsByteArray());
    }

    /**
     * 验证未带 Range、Range 语法错误或多区间请求时统一回退 200 全量返回并附带安全响应头
     *
     * @param header HTTP Range 请求头（可为 null）
     */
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

    /**
     * 验证超出文件长度或空文件下的不可满足 Range 返回 416 空响应，且不触发底层存储读取
     *
     * @param header HTTP Range 请求头
     * @param size   模拟文件总字节数
     */
    @ParameterizedTest
    @CsvSource({"bytes=2048-,2048", "bytes=-0,2048", "bytes=0-,0"})
    void unsatisfied(String header, long size) throws IOException {
        FileContent file = remote(size);
        MockHttpServletResponse response = read(file, header);
        assertEquals(416, response.getStatus());
        assertEquals("bytes */" + size, response.getHeader("Content-Range"));
        assertEquals(0, response.getContentAsByteArray().length);
        verifyNoMoreInteractions(oss);
    }

    /**
     * 验证全量与分段读取遭遇 OSS 对象缺失时均抛出 503 异常，且响应保持未提交状态
     *
     * @param header HTTP Range 请求头（可为 null）
     */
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
                () -> file.writeInline(request(header), response));
        assertEquals(503, failure.getStatus());
        assertFalse(response.isCommitted());
        assertNull(response.getHeader("Content-Disposition"));
    }

    /**
     * 验证全量输出音频时按 64 KiB 缓冲分块读取，末次仅读取剩余字节并关闭源流
     */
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

    /**
     * 验证写出响应流因客户端断开抛出 IOException 时依然能可靠关闭输入流
     */
    @Test
    void disconnected() throws IOException {
        ByteArrayInputStream input = spy(new ByteArrayInputStream(bytes));
        FileContent image = new FileContent("test.png", "image/png", bytes.length, null, () -> input);
        var response = mock(HttpServletResponse.class);
        when(response.getOutputStream()).thenThrow(new IOException("客户端断开"));
        assertThrows(IOException.class, () -> image.writeInline(request(null), response));
        verify(input).close();
    }

    /**
     * 使用默认样本字节长度创建指向测试 OSS 客户端的远程文件内容入口
     *
     * @return OSS 远程文件内容对象
     */
    private FileContent remote() {
        return remote(bytes.length);
    }

    /**
     * 创建指定字节大小且绑定模拟 OSS 客户端的远程文件内容入口
     *
     * @param size 模拟文件大小（字节）
     * @return OSS 远程文件内容对象
     */
    private FileContent remote(long size) {
        AliOssProperties properties = new AliOssProperties();
        properties.setEndpoint("https://oss.example.com");
        properties.setRegion("test");
        properties.setBucket("test");
        properties.setAccessKeyId("test");
        properties.setAccessKeySecret("test");
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("oss", new AliOssUtil(oss, properties));
        FileStorageUtils store = new FileStorageUtils(new FileProperties(), properties, beans.getBeanProvider(AliOssUtil.class));
        BlogFile file = new BlogFile();
        file.setStorageType(ContentConstant.STORAGE_OSS);
        file.setBucket(properties.getBucket());
        file.setObjectKey(properties.getKeyPrefix() + "audio/test.mp3");
        file.setMimeType("audio/mpeg");
        file.setSizeBytes(BigInteger.valueOf(size));
        return store.open(file, "test.mp3");
    }

    /**
     * 执行文件内联输出并返回填充完成后的模拟 HTTP 响应
     *
     * @param file   待输出的文件内容对象
     * @param header 可选 Range 请求头
     * @return 写入完成后的模拟响应对象
     */
    private MockHttpServletResponse read(FileContent file, String header) throws IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();
        file.writeInline(request(header), response);
        return response;
    }

    /**
     * 构造带可选 Range 请求头的模拟 GET 请求
     *
     * @param header 可选 Range 请求头
     * @return 模拟 HTTP 请求对象
     */
    private MockHttpServletRequest request(String header) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/content");
        if (header != null) {
            request.addHeader("Range", header);
        }
        return request;
    }
}
