package xyz.driftingleaves.admin.buildinfo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore

/**
 * 移动端登录凭据
 * 将令牌与签发站点、用户编号一起保存，供原生层核对请求身份。
 */
internal data class Credential(val origin: String, val userId: String, val token: String)

/**
 * 本机登录状态
 * 每次更换凭据时更新代次，供异步请求识别已过期的结果。
 */
internal data class CredentialState(val generation: String, val session: Credential?)

/**
 * 移动端凭据管理
 * 前台与后台共用加密存储，先写入本地文件再更新内存中的账号代次。
 */
internal object MobileCredentials {
  private const val keyAlias = "mobile-admin.session"
  private val generationPattern = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
  private var state: CredentialState? = null

  // 播放期间在会话锁内登记清理操作，后台请求导致登录失效时也要停止试听。
  internal var cancelAudio: (() -> Unit)? = null

  /** 读取当前凭据；若已保存凭据的站点与目标站点不一致，则清空旧会话。 */
  @Synchronized
  fun load(context: Context, origin: String): CredentialState {
    val current = load(context)
    if (current.session != null && current.session.origin != origin) {
      return checkNotNull(replace(context, current.generation, null))
    }
    return current
  }

  /** 从内存或本地加密文件加载当前凭据状态。 */
  @Synchronized
  fun load(context: Context): CredentialState {
    state?.let { return it }

    val encrypted = try {
      file(context).readFully()
    } catch (_: FileNotFoundException) {
      null
    }
    if (encrypted == null) {
      return CredentialState(UUID.randomUUID().toString(), null).also { state = it }
    }

    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, encrypted.copyOfRange(0, 12)))
    val payload = JSONObject(String(cipher.doFinal(encrypted, 12, encrypted.size - 12), Charsets.UTF_8))
    // 只接受完整的加密凭据。无效记录不参与认证，也不补写或迁移。
    val generation = payload.opt("generation") as? String
    val userId = payload.opt("userId") as? String
    val token = payload.opt("token") as? String
    val origin = payload.opt("origin") as? String
    if (generation == null || !generation.matches(generationPattern) ||
      userId == null || !userId.matches(articleIdPattern) || userId.toLongOrNull() == null ||
      token.isNullOrBlank() || origin.isNullOrBlank()) {
      return CredentialState(UUID.randomUUID().toString(), null).also { state = it }
    }
    return CredentialState(generation, Credential(origin, userId, token)).also { state = it }
  }

  /** 按预期代次原子替换或清空登录凭据，同时清理旧账号的授权与摘要状态。 */
  @Synchronized
  fun replace(context: Context, expectedGeneration: String, session: Credential?): CredentialState? {
    // 1. 只替换调用方持有的会话代次，避免覆盖刚登录的账号。
    if (state?.generation != expectedGeneration) {
      return null
    }
    // 2. 先持久化或删除加密凭据，成功后再更新内存。
    val next = CredentialState(UUID.randomUUID().toString(), session)
    if (session == null) {
      clear(file(context))
    } else {
      save(context, next, session)
    }
    // 3. 切换代次，并立即清理属于旧账号的摘要与提醒。
    state = next
    cancelAudio?.invoke()
    cancelAudio = null
    try {
      MobileSummary.accountChanged(context)
    } finally {
      // 只清除已核对过的旧代次，过期的退出请求不能干扰新账号。
      check(File(context.cacheDir, "admin-files/$expectedGeneration").deleteRecursively()) {
        "无法清理旧会话的文件缓存"
      }
    }
    return next
  }

  /** 使用 AndroidKeyStore AES-GCM 密钥加密并原子写入凭据文件。 */
  private fun save(context: Context, state: CredentialState, session: Credential) {
    val payload = JSONObject().put("origin", session.origin).put("generation", state.generation)
      .put("userId", session.userId).put("token", session.token)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key())
    val encrypted = cipher.iv + cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8))
    val file = file(context)
    val output = file.startWrite()
    try {
      output.write(encrypted)
      file.finishWrite(output)
    } catch (error: IOException) {
      file.failWrite(output)
      throw error
    }
  }

  private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "mobile-admin.session"))

  /** 删除本地凭据文件并确认磁盘上不再残留。 */
  private fun clear(file: AtomicFile) {
    file.delete()
    try {
      file.openRead().use { throw IOException("无法清理本机登录状态") }
    } catch (_: FileNotFoundException) {
      check(!file.baseFile.exists()) { "无法清理本机登录状态" }
    }
  }

  /** 获取或首次生成用于加密凭据的 AndroidKeyStore 对称密钥。 */
  private fun key(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val existing = store.getKey(keyAlias, null) as? SecretKey
    if (existing != null) {
      return existing
    }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(KeyGenParameterSpec.Builder(
      keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .build())
    return generator.generateKey()
  }
}
