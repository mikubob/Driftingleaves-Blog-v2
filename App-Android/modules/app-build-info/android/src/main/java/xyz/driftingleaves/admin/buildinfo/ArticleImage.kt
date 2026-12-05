package xyz.driftingleaves.admin.buildinfo

import java.io.InputStream
import java.io.ByteArrayOutputStream

internal val articleImageExtensions = mapOf("image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp")

// 限制读取量，文件选择器和 HTTP 响应都可能没有声明大小。
internal fun InputStream.readArticleImage(): ByteArray? {
  val output = ByteArrayOutputStream()
  val buffer = ByteArray(8192)
  while (true) {
    val count = read(buffer)
    if (count < 0) break
    if (output.size() + count > 10 * 1024 * 1024) return null
    output.write(buffer, 0, count)
  }
  return if (output.size() == 0) null else output.toByteArray()
}
