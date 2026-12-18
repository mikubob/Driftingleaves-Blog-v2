package com.xuan.service.impl;

import com.aliyun.oss.OSS;
import com.aliyun.oss.model.GeneratePresignedUrlRequest;
import com.aliyun.oss.model.GetObjectRequest;
import com.aliyun.oss.model.OSSObject;
import com.xuan.client.AliOssClient;
import com.xuan.config.OssConfig;
import com.xuan.constant.ContentConstant;
import com.xuan.controller.blog.FileController;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.store.FileStore;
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
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证公开音乐读取从引用检查到跳转或中转的完整流程。 */
class PublicMusicFileTest {

    private final AliOssProperties properties = new AliOssProperties();
    private final FileProperties local = new FileProperties();
    private final BlogFile file = new BlogFile();
    private final MusicMapper music = mock(MusicMapper.class);
    private final OSS oss = mock(OSS.class);

    /** 准备公开音频和离线签名用的测试配置。 */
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
        when(music.hasPublicFileReference(1L)).thenReturn(true);
    }

    /** 使用生产配置的 SDK 离线生成 V4 签名，检查地址和跳转头。 */
    @Test
    void signedRedirect() throws IOException {
        OSS sdk = new OssConfig().oss(properties);
        try {
            MockHttpServletResponse response = read(sdk);
            assertEquals(302, response.getStatus());
            URI url = URI.create(response.getHeader("Location"));
            assertEquals("https", url.getScheme());
            assertEquals("test-bucket.oss-cn-hangzhou.aliyuncs.com", url.getHost());
            assertEquals("/" + file.getObjectKey(), url.getPath());
            assertTrue(url.getQuery().contains("x-oss-signature="));
            assertTrue(!url.getQuery().contains("response-content-type="));
            assertTrue(!url.getQuery().contains("response-content-disposition="));
            assertEquals("no-store", response.getHeader("Cache-Control"));
            assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
            assertEquals("no-referrer", response.getHeader("Referrer-Policy"));
        } finally {
            sdk.shutdown();
        }
    }

    /** 验证 CDN 使用原对象路径，无需签名或读取 OSS。 */
    @Test
    void cdn() throws IOException {
        properties.setCdnDomain("https://cdn.example.com/");
        properties.validateEnabled();
        MockHttpServletResponse response = read(oss);
        assertEquals("https://cdn.example.com/" + file.getObjectKey(), response.getHeader("Location"));
        assertEquals("strict-origin-when-cross-origin", response.getHeader("Referrer-Policy"));
        assertEquals("no-store", response.getHeader("Cache-Control"));
        verifyNoInteractions(oss);
    }

    /** 验证 CDN 跳转前也必须校验对象目录。 */
    @Test
    void invalidKey() {
        properties.setCdnDomain("cdn.example.com");
        file.setObjectKey(properties.getKeyPrefix() + "audio/../test.mp3");
        assertEquals(400, assertThrows(BusinessException.class, () -> read(oss)).getStatus());
        verifyNoInteractions(oss);
    }

    /** 拒绝非 HTTPS 协议、路径、端口或空白的 CDN 配置。 */
    @ParameterizedTest
    @ValueSource(strings = {"https://", "/", "http://cdn.example.com", "cdn.example.com/x", "cdn.example.com:443", " cdn.example.com"})
    void invalidDomain(String domain) {
        properties.setCdnDomain(domain);
        assertThrows(IllegalArgumentException.class, properties::validateEnabled);
    }

    /** 验证无公开引用时直接返回 404，不能签名或打开对象。 */
    @Test
    void hidden() {
        when(music.hasPublicFileReference(1L)).thenReturn(false);
        assertEquals(404, assertThrows(BusinessException.class, () -> read(oss)).getStatus());
        verifyNoInteractions(oss);
    }

    /** 验证关闭跳转、非音频、内网地址和签名失败时仍能分段读取。 */
    @ParameterizedTest
    @ValueSource(strings = {"disabled", "lyrics", "image", "failure", "oss-cn-hangzhou-internal.aliyuncs.com",
            "localhost", "127.0.0.1", "10.0.0.1", "[::1]"})
    void streamed(String scenario) throws IOException {
        switch (scenario) {
            case "disabled" -> properties.setPublicAudioRedirect(false);
            case "lyrics" -> {
                file.setObjectKey(properties.getKeyPrefix() + "lyric/test.lrc");
                file.setMimeType("text/plain");
            }
            case "image" -> {
                file.setObjectKey(properties.getKeyPrefix() + "image/test.png");
                file.setMimeType("image/png");
            }
            case "failure" -> when(oss.generatePresignedUrl(any(GeneratePresignedUrlRequest.class)))
                    .thenThrow(new IllegalStateException());
            default -> properties.setEndpoint("https://" + scenario);
        }
        OSSObject object = new OSSObject();
        object.setObjectContent(new ByteArrayInputStream(new byte[]{2}));
        when(oss.getObject(any(GetObjectRequest.class))).thenReturn(object);
        assertPartial(read(oss));
        if (!"failure".equals(scenario)) {
            verify(oss, never()).generatePresignedUrl(any(GeneratePresignedUrlRequest.class));
        }
    }

    /** 验证本地音频始终使用文件流。 */
    @Test
    void localAudio(@TempDir Path directory) throws IOException {
        local.setLocalRoot(directory);
        file.setStorageType(ContentConstant.STORAGE_LOCAL);
        file.setBucket("");
        file.setObjectKey("audio/test.mp3");
        Files.createDirectory(directory.resolve("audio"));
        Files.write(directory.resolve(file.getObjectKey()), new byte[]{1, 2});
        assertPartial(read(oss));
        verifyNoInteractions(oss);
    }

    /** 检查实际响应只包含第二个字节。 */
    private void assertPartial(MockHttpServletResponse response) {
        assertEquals(206, response.getStatus());
        assertNull(response.getHeader("Location"));
        assertArrayEquals(new byte[]{2}, response.getContentAsByteArray());
    }

    /** 使用真实服务和存储组件发起单区间请求，隔离数据库。 */
    private MockHttpServletResponse read(OSS sdk) throws IOException {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("oss", new AliOssClient(sdk, properties));
        FileStore store = new FileStore(local, properties, beans.getBeanProvider(AliOssClient.class));
        FileMapper files = mock(FileMapper.class);
        when(files.scopedFile(1L, null)).thenReturn(file);
        FileServiceImpl service = new FileServiceImpl(null, files, null, music, null, null,
                null, store, null, null, mock(PlatformTransactionManager.class), null, null, null, null);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/blog/music/files/1/content");
        request.addHeader("Range", "bytes=1-");
        MockHttpServletResponse response = new MockHttpServletResponse();
        new FileController(service).music("1", request, response);
        return response;
    }
}
