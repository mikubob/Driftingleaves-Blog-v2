package com.xuan.config;

import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.AdminUserQueryDTO;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.dto.MessageAdminQueryDTO;
import com.xuan.dto.OAuthAuthorizeDTO;
import com.xuan.dto.PermissionQueryDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.entity.BlogMusic;
import com.xuan.entity.SysUser;
import com.xuan.enumeration.OAuthOperation;
import com.xuan.mapper.AuthorizationMapper.MenuGrant;
import com.xuan.service.impl.OAuthServiceImpl.OAuthTicket;
import com.xuan.service.impl.SubscriptionServiceImpl;
import com.xuan.vo.BatchFileResultsVO;
import com.xuan.vo.CategoryAdminVO;
import com.xuan.vo.LinkVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.MenuVO;
import com.xuan.vo.MobileSessionVO;
import com.xuan.vo.MusicAdminVO;
import com.xuan.vo.OAuthBindingVO;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.validation.DataBinder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模型契约测试类 - 验证实体、DTO 与 VO 模型的继承、参数绑定及序列化核心契约
 * 覆盖父类字段参与构建与缓存往返、查询参数绑定与分页上限校验、邮箱标准化、更新分组校验以及敏感字段脱敏等场景
 */
class ModelContractTest {

    private final JsonMapper web;

    /**
     * 初始化套用了 WebMvcConfiguration 定制规则的 JSON 映射器
     */
    ModelContractTest() {
        var builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        web = builder.build();
    }

    /**
     * 验证继承自父类的字段参与 Builder 构建、equals/hashCode、toString 以及 Redis 缓存序列化往返
     */
    @Test
    void inheritedFieldsParticipateInBuildersEqualityAndCache() {
        // 1. 构建两个属性相同的 ArticleRow 实例，验证等价性与哈希一致
        var created = LocalDateTime.of(2026, 4, 1, 12, 30);
        var row = ArticleRow.builder().articleId(9L).createTime(created).authorNickname("作者").build();
        var copy = ArticleRow.builder().articleId(9L).createTime(created).authorNickname("作者").build();
        assertEquals(row, copy);
        assertEquals(row.hashCode(), copy.hashCode());

        // 2. 修改继承字段后验证不等价，并核对 toString 与缓存序列化往返结果
        copy.setCreateTime(created.plusDays(1));
        assertNotEquals(row, copy);
        assertTrue(row.toString().contains("articleId=9"));
        var serializer = new RedisConfiguration().cacheSerializer();
        assertEquals(row, serializer.deserialize(serializer.serialize(row)));
    }

    /**
     * 验证继承查询属性的表单绑定、去空格处理以及各查询模型独立的分页上限约束
     */
    @Test
    void bindsInheritedQueryPropertiesAndKeepsIndependentLimits() {
        // 1. 验证后台文章查询默认值及通过 DataBinder 绑定继承字段
        var query = AdminArticleQueryDTO.builder().build();
        assertEquals(1, query.getPage());
        assertEquals(10, query.getPageSize());
        assertEquals(0, query.getTrash());
        var binder = new DataBinder(query);
        binder.bind(new MutablePropertyValues(Map.of("page", "2", "pageSize", "100", "keyword", " 文章 ")));
        assertFalse(binder.getBindingResult().hasErrors());
        assertEquals(2, query.getPage());
        assertEquals("文章", query.getKeyword());

        // 2. 验证会话与公开讨论查询各自的分页默认值与上限约束
        var conversation = DiscussionConversationQueryDTO.builder().build();
        assertNull(conversation.getPage());
        assertEquals(20, conversation.getPageSize());
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(validator.validate(query).isEmpty());
            query.setPageSize(101);
            assertEquals(1, validator.validate(query).size());
            var comments = DiscussionPublicQueryDTO.builder().pageSize(51).build();
            assertEquals(1, validator.validate(comments).size());
            comments.setPageSize(null);
            assertEquals(10, comments.getPageSize());
        }
    }

    /**
     * 验证共享关键字状态查询模型能正确绑定并拒绝非法状态枚举值
     */
    @Test
    void bindsSharedStatusAndRejectsUnknownValues() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            for (KeywordStatusQueryDTO query : List.of(new AdminUserQueryDTO(), new PermissionQueryDTO())) {
                var binder = new DataBinder(query);
                binder.bind(new MutablePropertyValues(Map.of("keyword", " admin ", "status", "1")));
                assertFalse(binder.getBindingResult().hasErrors());
                assertEquals("admin", query.getKeyword());
                assertEquals(1, query.getStatus());
                assertTrue(factory.getValidator().validate(query).isEmpty());
                query.setStatus(2);
                assertEquals(1, factory.getValidator().validate(query).size());
            }
        }
    }

    /**
     * 验证后台评论与留言查询保留各自筛选条件并执行独立分页与状态范围校验
     */
    @Test
    void keepsAdminFiltersAndSeparateDiscussionPageLimits() {
        var comments = CommentAdminQueryDTO.builder().articleId("8").userId("7").parentId("0")
                .status(2).pageSize(50).build();
        var messages = MessageAdminQueryDTO.builder().isSecret(1).status(2).pageSize(100).build();
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(validator.validate(comments).isEmpty());
            assertTrue(validator.validate(messages).isEmpty());
            assertEquals("8", comments.getArticleId());
            comments.setPageSize(51);
            comments.setStatus(3);
            messages.setStatus(-1);
            assertEquals(2, validator.validate(comments).size());
            assertEquals(1, validator.validate(messages).size());
        }
    }

    /**
     * 验证继承邮箱地址 DTO 的统一小写标准化、格式校验，以及验证码不出现在 toString 日志中
     */
    @Test
    void validatesInheritedAddressesWithoutExposingCodes() {
        // 1. 验证各邮箱子类反序列化时自动去空白转小写，并能拦截非法邮箱
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            for (var type : List.of(EmailCodeDTO.class, EmailLoginDTO.class, RegisterDTO.class)) {
                EmailAddressDTO body = web.readValue("""
                        {"email":" User@EXAMPLE.ORG "}
                        """, type);
                assertEquals("user@example.org", body.getEmail());
                body.setEmail("invalid");
                assertFalse(factory.getValidator().validateProperty(body, "email").isEmpty());
            }
        }

        // 2. 验证邮箱登录请求能正确读取验证码且 toString 不泄露明文验证码
        var login = web.readValue("""
                {"email":"user@example.org","emailCode":"012345"}
                """, EmailLoginDTO.class);
        assertEquals("012345", login.getEmailCode());
        assertFalse(login.toString().contains("012345"));
    }

    /**
     * 验证菜单详情 VO 不泄露树节点字段，并核对菜单树节点与批量文件结果的 JSON 结构
     */
    @Test
    void keepsTreeFieldsOutOfMenuDetailAndPreservesBatchItemShape() {
        // 1. 构造菜单授权记录并分别转换为详情视图与树节点视图
        var grant = new MenuGrant();
        grant.setMenuId(Long.MAX_VALUE);
        grant.setPermissionCode("sys:menu:query");
        grant.setIsVisible(0);
        var detail = web.valueToTree(MenuVO.from(grant));
        var node = web.valueToTree(MenuNodeVO.from(grant, List.of()));

        // 2. 校验详情不含树形扩展字段，节点包含长整型字符串 ID 与子节点数组
        assertEquals(16, detail.size());
        assertFalse(detail.has("permissionCode"));
        assertFalse(detail.has("children"));
        assertEquals("9223372036854775807", node.get("menuId").asString());
        assertEquals(0, node.get("isVisible").asInt());
        assertEquals("sys:menu:query", node.get("permissionCode").asString());
        assertTrue(node.get("children").isEmpty());

        // 3. 校验批量文件处理结果的 JSON 字段结构与长整型字符串序列化
        assertEquals(web.readTree("""
                {"results":[{"id":"45","httpStatus":403,"code":"FORBIDDEN","msg":"拒绝"}]}
                """), web.valueToTree(new BatchFileResultsVO(List.of(
                new BatchFileResultsVO.Item(45L, 403, "FORBIDDEN", "拒绝")))));
    }

    /**
     * 验证订阅确认与退订票据记录对象能通过标准 JSON 序列化无损往返
     */
    @Test
    void readsConfirmationAndUnsubscribePayloads() {
        var json = JsonMapper.builder().build();
        var time = LocalDateTime.of(2026, 4, 1, 12, 0);
        var confirmation = new SubscriptionServiceImpl.Confirmation(1, 2, "user@example.test", time);
        assertEquals(confirmation, json.readValue(json.writeValueAsString(confirmation), SubscriptionServiceImpl.Confirmation.class));
        var ticket = new SubscriptionServiceImpl.Unsubscribe(2, confirmation.email(), time, time);
        assertEquals(ticket, json.readValue(json.writeValueAsString(ticket), SubscriptionServiceImpl.Unsubscribe.class));
    }

    /**
     * 验证邮箱标准化、字符串与数字形态 Long ID 反序列化，以及手动排序列表的空白元素拦截
     */
    @Test
    void normalizesEmailAndBindsStringAndNumericIds() {
        // 1. 验证邮箱反序列化标准化与字符串/数值形式 Long 的兼容解析
        var body = web.readValue("""
                {"email":" User@EXAMPLE.ORG "}
                """, EmailAddressDTO.class);
        assertEquals("user@example.org", body.getEmail());
        assertEquals(Long.MAX_VALUE, web.readValue("\"9223372036854775807\"", Long.class));
        assertEquals(12L, web.readValue("12", Long.class));
        assertThrows(JacksonException.class, () -> web.readValue("\"invalid\"", Long.class));

        // 2. 验证手动排序 ID 列表中包含空白项时触发 Bean Validation 校验失败
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var ids = web.readValue("""
                    {"ids":["1"," "]}
                    """, ManualOrderDTO.class);
            assertEquals(1, factory.getValidator().validate(ids).size());
        }
    }

    /**
     * 验证全量替换更新时能区分缺省字段与显式清空为 null 的字段，并执行更新分组校验
     */
    @Test
    void distinguishesMissingAndExplicitlyClearedFieldsOnReplace() {
        // 1. 验证新建友链 DTO 补齐默认状态与排序值
        var create = web.readValue("""
                {"linkName":"站点","url":"https://example.org"}
                """, LinkCreateDTO.class);
        assertEquals(0, create.getStatus());
        assertEquals(0, create.getSortOrder());

        // 2. 验证更新 DTO 缺失必填描述字段时校验失败，显式置 null 后通过，空名称被拦截
        var replace = web.readValue("""
                {"linkName":"站点","url":"https://example.org","avatar":null,"sortOrder":0}
                """, LinkWriteDTO.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(validator.validate(create).isEmpty());
            assertEquals(1, validator.validate(replace, LinkWriteDTO.Update.class).size());
            replace.setDescription(null);
            assertTrue(validator.validate(replace, LinkWriteDTO.Update.class).isEmpty());
            replace.setLinkName(" ");
            assertEquals(1, validator.validate(replace, LinkWriteDTO.Update.class).size());
        }
    }

    /**
     * 验证响应视图中的大整数字符串输出、UTC 时间格式、隐藏原始 JSON 字段与空入参保护
     */
    @Test
    void preservesResponseNamesIntegerAndUtcFormats() {
        // 1. 校验 BigInteger 与分类 VO 的长整型字符串及 UTC 时间序列化格式
        assertEquals("\"9223372036854775808\"", web.writeValueAsString(BigInteger.TWO.pow(63)));
        var category = BlogCategory.builder().categoryId(Long.MAX_VALUE).categoryName("示例")
                .createTime(LocalDateTime.of(2026, 4, 1, 12, 30)).build();
        assertEquals(web.readTree("""
                {"categoryId":"9223372036854775807","categoryName":"示例","slug":null,
                 "description":null,"sortOrder":null,"status":null,
                 "createTime":"2026-04-01T12:30:00.000Z","updateTime":null}
                """), web.valueToTree(CategoryAdminVO.from(category)));

        // 2. 校验音乐管理 VO 仅输出数组结构且友链视图支持 null 入参安全转换
        var music = BlogMusic.builder().overrideFieldsJson("[]").overrideFields(List.of()).build();
        var tree = web.valueToTree(MusicAdminVO.from(music));
        assertFalse(tree.has("overrideFieldsJson"));
        assertTrue(tree.get("overrideFields").isArray());
        assertNull(LinkVO.from(null));
    }

    /**
     * 验证 OAuth 票据 JSON 结构稳定，且票据哈希、密码哈希与移动端令牌不会泄露至 toString 日志
     */
    @Test
    void keepsOAuthTicketShapeAndSensitiveFieldsOutOfLogs() {
        // 1. 反序列化 OAuth 授权请求并验证票据 JSON 往返结构
        var request = web.readValue("""
                {"operation":"BIND"}
                """, OAuthAuthorizeDTO.class);
        assertEquals(OAuthOperation.BIND, request.getOperation());
        var ticket = OAuthTicket.builder().operation(request.getOperation()).userId(9L).tokenHash("hidden")
                .binding(new OAuthBindingVO("source", LocalDateTime.of(2026, 4, 1, 12, 30))).build();
        var json = JsonMapper.builder().build();
        var raw = json.writeValueAsString(ticket);
        assertEquals(ticket, json.readValue(raw, OAuthTicket.class));
        assertTrue(json.readTree(raw).get("userId").isNumber());
        assertEquals("source", json.readTree(raw).get("binding").get("source").asString());

        // 2. 验证敏感字段均已从 toString 输出中排除
        assertFalse(ticket.toString().contains("hidden"));
        assertFalse(SysUser.builder().passwordHash("hidden").build().toString().contains("hidden"));
        assertFalse(MobileSessionVO.builder().token("hidden").build().toString().contains("hidden"));
    }
}
