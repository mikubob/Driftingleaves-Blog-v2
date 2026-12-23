package com.xuan.controller.admin;

import com.xuan.annotation.OperationLog;
import com.xuan.config.RateLimitConfiguration;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.handler.GlobalExceptionHandler;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.service.IUserService;
import com.xuan.service.impl.OperationLogServiceImpl;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.OperationLogTypeVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.MethodMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 操作日志类型测试类 - 验证后台操作日志类型字典接口与权限边界的核心行为
 * 覆盖固定路径字典返回、ALL/SELF 数据范围鉴权、批量注解与字典码一致性校验，以及批量升序删除等场景
 */
class OperationLogTypeTest {

    private static final String TYPES_PATH = "/admin/operation-logs/types";
    private final OperationLogMapper logs = mock(OperationLogMapper.class);
    private final AuthorizationProvider authorization = mock(AuthorizationProvider.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private OperationLogServiceImpl service;
    private MockMvc mvc;

    /**
     * 组装真实操作日志控制器与服务实例，并配置默认用户、会话与权限替身
     */
    @BeforeEach
    void setUp() {
        IUserService userService = mock(IUserService.class);
        when(userService.requireCurrent()).thenReturn(7L);
        when(authorization.requireScope(7L, "admin:access")).thenReturn("ALL");
        when(authorization.requireScope(7L, "sys:log:query")).thenReturn("ALL");
        SessionUtils sessions = mock(SessionUtils.class);
        when(sessions.currentUserId()).thenReturn(7L);
        AdminGuard guard = new AdminGuard(userService, sessions, authorization);
        service = new OperationLogServiceImpl(logs, guard, json, null, null);
        mvc = MockMvcBuilders.standaloneSetup(new OperationLogController(service))
                .setControllerAdvice(new GlobalExceptionHandler(mock(RateLimitConfiguration.class)))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(json))
                .build();
    }

    /**
     * 验证查询固定字典路径时返回标准响应包装及完整操作类型列表
     */
    @Test
    void returnsDictionaryOnFixedPath() throws Exception {
        MvcResult result = mvc.perform(get(TYPES_PATH)).andExpect(status().isOk()).andReturn();
        JsonNode response = responseBody(result);
        assertEquals("OK", response.path("code").stringValue());
        assertTrue(response.path("errors").isArray());
        assertTrue(response.path("errors").isEmpty());
        assertEquals(json.readTree("""
                [
                  {"code": "create", "label": "新增"},
                  {"code": "update", "label": "更新"},
                  {"code": "delete", "label": "删除"},
                  {"code": "status", "label": "更新状态"},
                  {"code": "review", "label": "审核"},
                  {"code": "restore", "label": "恢复"},
                  {"code": "purge", "label": "永久删除"},
                  {"code": "block", "label": "封禁"},
                  {"code": "unblock", "label": "解封"},
                  {"code": "grant", "label": "授权"},
                  {"code": "reply", "label": "回复"},
                  {"code": "upload", "label": "上传"},
                  {"code": "sort-order", "label": "调整排序"},
                  {"code": "revoke-sessions", "label": "撤销会话"},
                  {"code": "batch-status", "label": "批量更新状态"},
                  {"code": "batch-review", "label": "批量审核"},
                  {"code": "batch-restore", "label": "批量恢复"},
                  {"code": "batch-delete", "label": "批量删除"},
                  {"code": "batch-purge", "label": "批量永久删除"},
                  {"code": "batch-block", "label": "批量封禁"},
                  {"code": "batch-unblock", "label": "批量解封"}
                ]
                """), response.path("data"));
    }

    /**
     * 验证日志查询权限仅为 SELF 范围时拒绝访问并返回 403 FORBIDDEN
     */
    @Test
    void deniesSelfScope() throws Exception {
        when(authorization.requireScope(7L, "sys:log:query")).thenReturn("SELF");
        MvcResult result = mvc.perform(get(TYPES_PATH)).andExpect(status().isForbidden()).andReturn();
        assertEquals("FORBIDDEN", responseBody(result).path("code").stringValue());
    }

    /**
     * 验证删除日志权限仅为 SELF 范围时优先拒绝，不查询目标也不触发批量删除
     */
    @Test
    void checksScopeBeforeReadingLogs() {
        when(authorization.requireScope(7L, "sys:log:delete")).thenReturn("SELF");

        BusinessException denied = assertThrows(BusinessException.class, () -> service.deleteBatch(List.of("9")));

        assertEquals(403, denied.getStatus());
        verify(logs, never()).deleteByIds(List.of(9L));
    }

    /**
     * 验证类路径下全部 @OperationLog 声明的类型码及其单条降级码与字典接口完全一致
     */
    @Test
    void coversAllRecordedTypes() throws IOException {
        // 1. 扫描类路径下所有带 @OperationLog 注解的方法，收集声明类型码及对应的单条类型码
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        CachingMetadataReaderFactory reader = new CachingMetadataReaderFactory(resolver);
        String annotation = OperationLog.class.getName();
        Set<String> expected = new HashSet<>();
        for (Resource resource : resolver.getResources("classpath*:com/xuan/**/*.class")) {
            for (MethodMetadata method : reader.getMetadataReader(resource).getAnnotationMetadata()
                    .getAnnotatedMethods(annotation)) {
                Map<String, Object> attributes = method.getAnnotationAttributes(annotation);
                assertNotNull(attributes);
                OperationLogType type = (OperationLogType) attributes.get("type");
                String code = type.getCode();
                expected.add(code);
                String singleCode = code.startsWith("batch-") ? code.substring("batch-".length()) : code;
                assertEquals(singleCode, type.getSingleType().getCode(), code);
                expected.add(singleCode);
            }
        }
        assertTrue(expected.containsAll(Set.of("sort-order", "revoke-sessions", "status", "batch-status")));

        // 2. 校验字典返回的类型码无重复、格式合规、含中文标签，且集合与扫描结果完全一致
        List<OperationLogTypeVO> entries = service.listTypes();
        Set<String> actual = new HashSet<>();
        for (OperationLogTypeVO entry : entries) {
            assertTrue(actual.add(entry.getCode()), "重复的类型码 " + entry.getCode());
            assertTrue(entry.getCode().matches("[A-Za-z0-9:_-]{1,32}"), entry.getCode());
            assertTrue(entry.getLabel().codePoints().anyMatch(point -> Character.UnicodeScript.of(point)
                    == Character.UnicodeScript.HAN), entry.getCode());
        }
        assertEquals(expected, actual);
    }

    /**
     * 将 MockMvc 响应体字节解析为 JSON 树节点
     *
     * @param result MockMvc 执行结果
     * @return 响应体对应的 JsonNode
     */
    private JsonNode responseBody(MvcResult result) {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    /**
     * 验证具备 ALL 权限时按 ID 升序归一化并一次提交整批日志删除
     */
    @Test
    void deletesLogsTogether() {
        when(authorization.requireScope(7L, "sys:log:delete")).thenReturn("ALL");
        List<Long> ids = List.of(4L, 9L);
        when(logs.deleteByIds(ids)).thenReturn(2);

        service.deleteBatch(List.of("9", "4"));

        verify(logs).deleteByIds(ids);
    }
}
