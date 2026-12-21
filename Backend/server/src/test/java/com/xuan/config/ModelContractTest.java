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

/** 验证模型继承、请求绑定以及 Web 和缓存各自的序列化规则。 */
class ModelContractTest {

    private final JsonMapper web;

    ModelContractTest() {
        var builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        web = builder.build();
    }

    @Test
    void inheritedFieldsParticipateInBuildersEqualityAndCache() {
        var created = LocalDateTime.of(2026, 4, 1, 12, 30);
        var row = ArticleRow.builder().articleId(9L).createTime(created).authorNickname("作者").build();
        var copy = ArticleRow.builder().articleId(9L).createTime(created).authorNickname("作者").build();
        assertEquals(row, copy);
        assertEquals(row.hashCode(), copy.hashCode());
        copy.setCreateTime(created.plusDays(1));
        assertNotEquals(row, copy);
        assertTrue(row.toString().contains("articleId=9"));
        var serializer = new RedisConfiguration().cacheSerializer();
        assertEquals(row, serializer.deserialize(serializer.serialize(row)));
    }

    @Test
    void bindsInheritedQueryPropertiesAndKeepsIndependentLimits() {
        var query = AdminArticleQueryDTO.builder().build();
        assertEquals(1, query.getPage());
        assertEquals(10, query.getPageSize());
        assertEquals(0, query.getTrash());
        var binder = new DataBinder(query);
        binder.bind(new MutablePropertyValues(Map.of("page", "2", "pageSize", "100", "keyword", " 文章 ")));
        assertFalse(binder.getBindingResult().hasErrors());
        assertEquals(2, query.getPage());
        assertEquals("文章", query.getKeyword());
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

    @Test
    void validatesInheritedAddressesWithoutExposingCodes() {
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
        var login = web.readValue("""
                {"email":"user@example.org","emailCode":"012345"}
                """, EmailLoginDTO.class);
        assertEquals("012345", login.getEmailCode());
        assertFalse(login.toString().contains("012345"));
    }

    @Test
    void keepsTreeFieldsOutOfMenuDetailAndPreservesBatchItemShape() {
        var grant = new MenuGrant();
        grant.setMenuId(Long.MAX_VALUE);
        grant.setPermissionCode("sys:menu:query");
        grant.setIsVisible(0);
        var detail = web.valueToTree(MenuVO.from(grant));
        var node = web.valueToTree(MenuNodeVO.from(grant, List.of()));
        assertEquals(16, detail.size());
        assertFalse(detail.has("permissionCode"));
        assertFalse(detail.has("children"));
        assertEquals("9223372036854775807", node.get("menuId").asString());
        assertEquals(0, node.get("isVisible").asInt());
        assertEquals("sys:menu:query", node.get("permissionCode").asString());
        assertTrue(node.get("children").isEmpty());
        assertEquals(web.readTree("""
                {"results":[{"id":"45","httpStatus":403,"code":"FORBIDDEN","msg":"拒绝"}]}
                """), web.valueToTree(new BatchFileResultsVO(List.of(
                new BatchFileResultsVO.Item(45L, 403, "FORBIDDEN", "拒绝")))));
    }

    @Test
    void readsConfirmationAndUnsubscribePayloads() {
        var json = JsonMapper.builder().build();
        var time = LocalDateTime.of(2026, 4, 1, 12, 0);
        var confirmation = new SubscriptionServiceImpl.Confirmation(1, 2, "user@example.test", time);
        assertEquals(confirmation, json.readValue(json.writeValueAsString(confirmation), SubscriptionServiceImpl.Confirmation.class));
        var ticket = new SubscriptionServiceImpl.Unsubscribe(2, confirmation.email(), time, time);
        assertEquals(ticket, json.readValue(json.writeValueAsString(ticket), SubscriptionServiceImpl.Unsubscribe.class));
    }

    @Test
    void normalizesEmailAndBindsStringAndNumericIds() {
        var body = web.readValue("""
                {"email":" User@EXAMPLE.ORG "}
                """, EmailAddressDTO.class);
        assertEquals("user@example.org", body.getEmail());
        assertEquals(Long.MAX_VALUE, web.readValue("\"9223372036854775807\"", Long.class));
        assertEquals(12L, web.readValue("12", Long.class));
        assertThrows(JacksonException.class, () -> web.readValue("\"invalid\"", Long.class));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var ids = web.readValue("""
                    {"ids":["1"," "]}
                    """, ManualOrderDTO.class);
            assertEquals(1, factory.getValidator().validate(ids).size());
        }
    }

    @Test
    void distinguishesMissingAndExplicitlyClearedFieldsOnReplace() {
        var create = web.readValue("""
                {"linkName":"站点","url":"https://example.org"}
                """, LinkCreateDTO.class);
        assertEquals(0, create.getStatus());
        assertEquals(0, create.getSortOrder());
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

    @Test
    void preservesResponseNamesIntegerAndUtcFormats() {
        assertEquals("\"9223372036854775808\"", web.writeValueAsString(BigInteger.TWO.pow(63)));
        var category = BlogCategory.builder().categoryId(Long.MAX_VALUE).categoryName("示例")
                .createTime(LocalDateTime.of(2026, 4, 1, 12, 30)).build();
        assertEquals(web.readTree("""
                {"categoryId":"9223372036854775807","categoryName":"示例","slug":null,
                 "description":null,"sortOrder":null,"status":null,
                 "createTime":"2026-04-01T12:30:00.000Z","updateTime":null}
                """), web.valueToTree(CategoryAdminVO.from(category)));
        var music = BlogMusic.builder().overrideFieldsJson("[]").overrideFields(List.of()).build();
        var tree = web.valueToTree(MusicAdminVO.from(music));
        assertFalse(tree.has("overrideFieldsJson"));
        assertTrue(tree.get("overrideFields").isArray());
        assertNull(LinkVO.from(null));
    }

    @Test
    void keepsOAuthTicketShapeAndSensitiveFieldsOutOfLogs() {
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
        assertFalse(ticket.toString().contains("hidden"));
        assertFalse(SysUser.builder().passwordHash("hidden").build().toString().contains("hidden"));
        assertFalse(MobileSessionVO.builder().token("hidden").build().toString().contains("hidden"));
    }
}
