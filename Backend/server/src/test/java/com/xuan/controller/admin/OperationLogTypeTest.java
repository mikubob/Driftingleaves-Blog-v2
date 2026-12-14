package com.xuan.controller.admin;

import com.xuan.annotation.OperationLog;
import com.xuan.enumeration.OperationLogType;
import com.xuan.handle.GlobalExceptionHandler;
import com.xuan.handle.RequestParamAdvice;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IUserService;
import com.xuan.service.impl.OperationLogServiceImpl;
import com.xuan.session.SessionManager;
import com.xuan.vo.OperationLogTypeVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.MethodMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.http.MediaType;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 验证操作类型字典、查询权限和请求参数。 */
class OperationLogTypeTest {

    private static final String TYPES_PATH = "/admin/operation-logs/types";
    private static final Set<String> TONES = Set.of("success", "primary", "warning", "danger", "info");
    private final AuthorizationProvider authorization = mock(AuthorizationProvider.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private OperationLogServiceImpl service;
    private MockMvc mvc;

    /** 使用实际控制器和服务，替换账号、会话与权限查询。 */
    @BeforeEach
    void setUp() {
        IUserService userService = mock(IUserService.class);
        when(userService.requireCurrent()).thenReturn(7L);
        when(authorization.requireScope(7L, "admin:access")).thenReturn("ALL");
        when(authorization.requireScope(7L, "sys:log:query")).thenReturn("ALL");
        service = new OperationLogServiceImpl(null, null, userService, mock(SessionManager.class), authorization, null);
        mvc = MockMvcBuilders.standaloneSetup(new OperationLogController(service))
                .setControllerAdvice(new RequestParamAdvice(), new GlobalExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(json))
                .build();
    }

    /** 查询固定路径，返回类型数组和标准结果包。 */
    @Test
    void returnsDictionaryOnFixedPath() throws Exception {
        MvcResult result = mvc.perform(get(TYPES_PATH)).andExpect(status().isOk()).andReturn();
        JsonNode response = responseBody(result);
        assertEquals("OK", response.path("code").stringValue());
        assertTrue(response.path("errors").isArray());
        assertTrue(response.path("errors").isEmpty());
        assertEquals(json.readTree("""
                [
                  {"code": "create", "label": "新增", "tone": "success"},
                  {"code": "update", "label": "更新", "tone": "primary"},
                  {"code": "delete", "label": "删除", "tone": "danger"},
                  {"code": "status", "label": "更新状态", "tone": "primary"},
                  {"code": "review", "label": "审核", "tone": "warning"},
                  {"code": "restore", "label": "恢复", "tone": "success"},
                  {"code": "purge", "label": "永久删除", "tone": "danger"},
                  {"code": "block", "label": "封禁", "tone": "warning"},
                  {"code": "unblock", "label": "解封", "tone": "success"},
                  {"code": "grant", "label": "授权", "tone": "primary"},
                  {"code": "reply", "label": "回复", "tone": "primary"},
                  {"code": "upload", "label": "上传", "tone": "success"},
                  {"code": "sort-order", "label": "调整排序", "tone": "primary"},
                  {"code": "revoke-sessions", "label": "撤销会话", "tone": "warning"},
                  {"code": "batch-status", "label": "批量更新状态", "tone": "primary"},
                  {"code": "batch-review", "label": "批量审核", "tone": "warning"},
                  {"code": "batch-restore", "label": "批量恢复", "tone": "success"},
                  {"code": "batch-delete", "label": "批量删除", "tone": "danger"},
                  {"code": "batch-purge", "label": "批量永久删除", "tone": "danger"},
                  {"code": "batch-block", "label": "批量封禁", "tone": "warning"},
                  {"code": "batch-unblock", "label": "批量解封", "tone": "success"}
                ]
                """), response.path("data"));
    }

    /** 拒绝没有 ALL 范围的日志查询。 */
    @Test
    void deniesSelfScope() throws Exception {
        when(authorization.requireScope(7L, "sys:log:query")).thenReturn("SELF");
        MvcResult result = mvc.perform(get(TYPES_PATH)).andExpect(status().isForbidden()).andReturn();
        assertEquals("FORBIDDEN", responseBody(result).path("code").stringValue());
    }

    /** 拒绝查询参数和请求体。 */
    @Test
    void rejectsQueryParametersAndBody() throws Exception {
        MvcResult query = mvc.perform(get(TYPES_PATH).queryParam("page", "1"))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertEquals("VALIDATION_ERROR", responseBody(query).path("code").stringValue());
        MvcResult body = mvc.perform(get(TYPES_PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertEquals("VALIDATION_ERROR", responseBody(body).path("code").stringValue());
    }

    /** 核对所有注解声明及批量只选一条时写入的类型码。 */
    @Test
    void coversAllRecordedTypes() throws IOException {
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

        List<OperationLogTypeVO> entries = service.listTypes();
        Set<String> actual = new HashSet<>();
        for (OperationLogTypeVO entry : entries) {
            assertTrue(actual.add(entry.code()), "重复的类型码 " + entry.code());
            assertTrue(entry.code().matches("[A-Za-z0-9:_-]{1,32}"), entry.code());
            assertTrue(entry.label().codePoints().anyMatch(point -> Character.UnicodeScript.of(point)
                    == Character.UnicodeScript.HAN), entry.code());
            assertTrue(TONES.contains(entry.tone()), entry.code());
        }
        assertEquals(expected, actual);
    }

    /** 读取 MVC 响应中的 JSON。 */
    private JsonNode responseBody(MvcResult result) {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }
}
