package com.xuan.service.impl;

import com.aliyun.oss.OSS;
import com.aliyun.oss.model.GetObjectRequest;
import com.aliyun.oss.model.OSSObject;
import com.xuan.constant.ContentConstant;
import com.xuan.controller.blog.FileController;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.utils.AliOssUtil;
import com.xuan.utils.FileStorageUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 公开音乐文件服务测试类 - 验证文件服务实现类在公开音频与歌词分发链路中的核心业务逻辑与边界场景
 * 覆盖 CDN 302 跳转与安全响应头、非法路径与域名配置拦截、未公开文件 404 保护、OSS 区间流式中转及本地音频读取等场景
 */
class PublicMusicFileTest {

    private final AliOssProperties properties = new AliOssProperties();
    private final FileProperties local = new FileProperties();
    private final BlogFile file = new BlogFile();
    private final MusicMapper music = mock(MusicMapper.class);
    private final OSS oss = mock(OSS.class);

    /**
     * 每个测试用例执行前初始化 OSS 基础配置及可公开访问的音频文件测试记录
     */
    @BeforeEach
    void prepare() {
        properties.setEndpoint("https://oss-cn-hangzhou.aliyuncs.com");
        properties.setRegion("cn-hangzhou");
        properties.setBucket("test-bucket");
        properties.setAccessKeyId("test");
        properties.setAccessKeySecret("test");
        file.setStorageType(ContentConstant.STORAGE_OSS);
        file.setBucket(properties.getBucket());
        file.setObjectKey(properties.getKeyPrefix() + "audio/test.mp3");
        file.setOriginalName("测试 音频.mp3");
        file.setMimeType("audio/mpeg");
        file.setSizeBytes(BigInteger.TWO);
        when(music.publicFile(1L)).thenReturn(file);
    }

    /**
     * 验证配置合法 CDN 域名后，公开音频直接返回 302 重定向与安全响应头且不调用 OSS SDK
     */
    @Test
    void cdn() throws IOException {
        properties.setCdnDomain("https://cdn.example.com/");
        properties.validateEnabled();
        MockHttpServletResponse response = read(oss);
        assertEquals(302, response.getStatus());
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertEquals("https://cdn.example.com/" + file.getObjectKey(), response.getHeader("Location"));
        assertEquals("strict-origin-when-cross-origin", response.getHeader("Referrer-Policy"));
        assertEquals("no-store", response.getHeader("Cache-Control"));
        verifyNoInteractions(oss);
    }

    /**
     * 验证公开歌词文件同样通过固定 CDN 地址执行 302 跳转且不触达 OSS
     */
    @Test
    void redirectsLyric() throws IOException {
        properties.setCdnDomain("cdn.example.com");
        file.setObjectKey(properties.getKeyPrefix() + "lyric/test.lrc");
        file.setMimeType("text/plain");
        assertEquals("https://cdn.example.com/" + file.getObjectKey(), read(oss).getHeader("Location"));
        verifyNoInteractions(oss);
    }

    /**
     * 验证对象键包含路径穿越字符时，在执行 CDN 跳转前直接返回 400 业务异常
     */
    @Test
    void invalidKey() {
        properties.setCdnDomain("cdn.example.com");
        file.setObjectKey(properties.getKeyPrefix() + "audio/../test.mp3");
        assertEquals(400, assertThrows(BusinessException.class, () -> read(oss)).getStatus());
        verifyNoInteractions(oss);
    }

    /**
     * 验证校验启用的 CDN 域名配置时，拒绝非 HTTPS 协议、含路径或端口、含空白及 OSS 源站域名
     *
     * @param domain 待校验的非法 CDN 域名配置
     */
    @ParameterizedTest
    @ValueSource(strings = {"https://", "/", "http://cdn.example.com", "cdn.example.com/x", "cdn.example.com:443",
            " cdn.example.com", "oss-cn-hangzhou.aliyuncs.com", "test-bucket.oss-cn-hangzhou.aliyuncs.com"})
    void invalidDomain(String domain) {
        properties.setCdnDomain(domain);
        assertThrows(IllegalArgumentException.class, properties::validateEnabled);
    }

    /**
     * 验证文件没有公开音乐引用时直接返回 404，既不跳转也不读取底层对象存储
     */
    @Test
    void hidden() {
        when(music.publicFile(1L)).thenReturn(null);
        assertEquals(404, assertThrows(BusinessException.class, () -> read(oss)).getStatus());
        verifyNoInteractions(oss);
    }

    /**
     * 验证未配置 CDN 时，无论是公网还是内网 OSS 端点均按 Range 请求区间流式中转返回 206
     *
     * @param endpoint OSS 访问端点域名
     */
    @ParameterizedTest
    @ValueSource(strings = {"oss-cn-hangzhou.aliyuncs.com", "oss-cn-hangzhou-internal.aliyuncs.com"})
    void streamed(String endpoint) throws IOException {
        properties.setEndpoint("https://" + endpoint);
        OSSObject object = new OSSObject();
        object.setObjectContent(new ByteArrayInputStream(new byte[]{2}));
        when(oss.getObject(any(GetObjectRequest.class))).thenReturn(object);
        assertPartial(read(oss));
    }

    /**
     * 验证本地存储的音频文件即使配置了 CDN 域名仍始终走本地文件流分段输出，不触发 OSS 调用
     *
     * @param directory JUnit 提供的临时本地存储目录
     */
    @Test
    void localAudio(@TempDir Path directory) throws IOException {
        properties.setCdnDomain("cdn.example.com");
        local.setLocalRoot(directory);
        file.setStorageType(ContentConstant.STORAGE_LOCAL);
        file.setBucket("");
        file.setObjectKey("audio/test.mp3");
        Files.createDirectory(directory.resolve("audio"));
        Files.write(directory.resolve(file.getObjectKey()), new byte[]{1, 2});
        assertPartial(read(oss));
        verifyNoInteractions(oss);
    }

    /**
     * 断言响应为 206 分段内容、无重定向头，且仅包含请求的第二个字节
     *
     * @param response 模拟 HTTP 响应对象
     */
    private void assertPartial(MockHttpServletResponse response) {
        assertEquals(206, response.getStatus());
        assertNull(response.getHeader("Location"));
        assertArrayEquals(new byte[]{2}, response.getContentAsByteArray());
    }

    /**
     * 通过真实控制器、文件服务与存储组件发起带字节区间头的公开音乐内容读取请求
     *
     * @param sdk 模拟阿里云 OSS 客户端
     * @return 执行后的模拟 HTTP 响应对象
     */
    private MockHttpServletResponse read(OSS sdk) throws IOException {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("oss", new AliOssUtil(sdk, properties));
        FileStorageUtils store = new FileStorageUtils(local, properties, beans.getBeanProvider(AliOssUtil.class));
        FileMapper files = mock(FileMapper.class);
        FileServiceImpl service = new FileServiceImpl(null, files, null, music, null, null,
                null, store, null, null, mock(PlatformTransactionManager.class), null, null, null);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/blog/music/files/1/content");
        request.addHeader("Range", "bytes=1-");
        MockHttpServletResponse response = new MockHttpServletResponse();
        new FileController(service).music("1", request, response);
        return response;
    }
}
