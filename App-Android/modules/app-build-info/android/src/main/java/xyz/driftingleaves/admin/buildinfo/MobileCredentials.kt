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

internal data class Credential(val origin: String, val userId: String, val token: String)

internal data class CredentialState(val generation: String, val session: Credential?)

// 前台和后台在同一进程使用同一份凭据，换号时先写入磁盘再更新代次。
internal object MobileCredentials {
  private const val keyAlias = "mobile-admin.session"
  private var state: CredentialState? = null

  @Synchronized
  fun load(context: Context, origin: String): CredentialState {
    val current = load(context)
    if (current.session != null && current.session.origin != origin) {
      return checkNotNull(replace(context, current.generation, null))
    }
    return current
  }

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
    val session = Credential(payload.getString("origin"), payload.getString("userId"), payload.getString("token"))
    val generation = payload.optString("generation").ifBlank { UUID.randomUUID().toString() }
    val restored = CredentialState(generation, session)
    if (!payload.has("generation")) {
      save(context, restored, session)
    }
    return restored.also { state = it }
  }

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
    MobileSummary.accountChanged(context)
    return next
  }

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

  private fun clear(file: AtomicFile) {
    file.delete()
    try {
      file.openRead().use { throw IOException("无法清理本机登录状态") }
    } catch (_: FileNotFoundException) {
      check(!file.baseFile.exists()) { "无法清理本机登录状态" }
    }
  }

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
