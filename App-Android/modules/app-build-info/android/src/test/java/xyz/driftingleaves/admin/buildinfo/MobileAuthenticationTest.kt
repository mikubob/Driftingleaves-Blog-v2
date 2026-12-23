package xyz.driftingleaves.admin.buildinfo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 移动端身份核验测试
 * 区分单个请求被拒绝、核验失败和确实失去访问权限，检查返回结果是否泄露本人资料。
 */
class MobileAuthenticationTest {
  private val session = Credential("https://admin.example", "42", "test")
  private val unauthorized = ApiReply(401, "UNAUTHENTICATED")

  @Test
  fun rejectedEndpointKeepsSessionAndNeverReturnsProfile() {
    var calls = 0
    val result = unauthorized.verifyAuthentication(session) {
      assertSame(session, it)
      calls++
      ApiReply(200, "OK", "profile")
    }
    assertEquals(1, calls)
    assertEquals("REQUEST_AUTH_REJECTED", result.code)
    assertFalse(result.endsSession)
    assertNull(result.data)
  }

  @Test
  fun failedVerificationDoesNotClearCredentialsOrReportSuccess() {
    for (check in listOf(ApiReply(0, "NETWORK"), ApiReply(503, "UNAUTHENTICATED"), ApiReply(401, "INVALID_RESPONSE"))) {
      val result = unauthorized.verifyAuthentication(session) { check }
      assertFalse(result.endsSession)
      assertEquals("SESSION_CHECK_FAILED", result.code)
    }
  }

  @Test
  fun confirmedLossOfAccessEndsSession() {
    for (check in listOf(unauthorized, ApiReply(403, "FORBIDDEN"), ApiReply(403, "ACCOUNT_DISABLED"),
      ApiReply(409, "SESSION_ACCOUNT_CHANGED"))) {
      assertTrue(unauthorized.verifyAuthentication(session) { check }.endsSession)
    }
  }

  @Test
  fun otherResponsesNeverTriggerVerification() {
    for (reply in listOf(ApiReply(201, "OK"), ApiReply(403, "FORBIDDEN"), ApiReply(401, "AUTH_FAILED"),
      ApiReply(409, "STATE_CONFLICT"), ApiReply(500, "UNAUTHENTICATED"))) {
      assertSame(reply, reply.verifyAuthentication(session) { error("不应请求本人资料") })
      assertFalse(reply.endsSession)
    }
  }
}
