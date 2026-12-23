/**
 * 歌词加载与解析
 * 匿名读取歌词文件，按播放时间匹配当前歌词，同一时刻取最后一句。
 */
import axios from 'axios'

const MAX_LYRIC_BYTES = 1024 * 1024

/** 外部歌词读取实例，使用 fetch 适配器确保匿名读取并支持流式限制体积。 */
export const lyricsHttp = axios.create({
  adapter: 'fetch',
  withCredentials: false,
  responseType: 'stream',
  validateStatus: () => true,
  fetchOptions: { cache: 'no-store' },
})

/**
 * 解析歌词，将 LRC/JSON 转为秒数和文本，TXT 保留全文，不按 HTML 显示。
 * @param {string} source 歌词原文
 * @param {string} type 歌词格式
 * @returns {Array<object>} 歌词行及对应秒数
 */
export function parseLyrics(source, type) {
  const text = source.replace(/^\uFEFF/, '')
  if (!text.trim() || /(?![\t\n\r])\p{Cc}/u.test(text)) {
    throw new Error('歌词内容无效。')
  }
  if (type === 'txt') {
    return [{ time: null, text }]
  }
  if (type === 'json') {
    const lines = JSON.parse(text)
    if (!Array.isArray(lines) || !lines.length || !lines.every((line) =>
      line && typeof line.time === 'number' && Number.isFinite(line.time) && line.time >= 0
      && typeof line.text === 'string')) {
      throw new Error('JSON 歌词须为含 time（秒）和 text 的数组。')
    }
    return lines.sort((left, right) => left.time - right.time)
  }
  if (type !== 'lrc') {
    throw new Error('不支持的歌词格式。')
  }
  const offsets = [...text.matchAll(/\[offset:([+-]?\d+)\]/gi)]
  const offset = offsets.length ? Number(offsets.at(-1)[1]) / 1000 : 0
  if (!Number.isFinite(offset)) {
    throw new Error('歌词偏移量无效。')
  }
  const lines = []
  for (const line of text.split(/\r\n?|\n/)) {
    const stamps = [...line.matchAll(/\[(\d{1,6}):([0-5]\d(?:\.\d{1,3})?)\]/g)]
    if (!stamps.length) {
      continue
    }
    const words = line.replace(/\[[^\]]*\]/g, '').trim()
    for (const stamp of stamps) {
      lines.push({ time: Number(stamp[1]) * 60 + Number(stamp[2]) - offset, text: words })
    }
  }
  if (!lines.length) {
    throw new Error('LRC 歌词缺少有效时间标签。')
  }
  return lines.sort((left, right) => left.time - right.time)
}

/** 在按时间排序的歌词中查找已开始的最后一句，同一时间取最后一行。 */
export function findLyricText(lines, seconds) {
  let start = 0
  let end = lines.length
  while (start < end) {
    const middle = Math.floor((start + end) / 2)
    if (lines[middle].time <= seconds) {
      start = middle + 1
    } else {
      end = middle
    }
  }
  return lines[start - 1]?.text ?? ''
}

/**
 * 外部歌词同样限 1 MiB，直接匿名流式读取；切歌或关闭面板时调用方取消请求。
 * @param {string} url 歌词地址
 * @param {string} type 歌词格式
 * @param {AbortSignal} [signal] 切歌时的取消信号
 * @returns {Promise<Array<object>>} 解析后的歌词行
 */
export async function loadLyrics(url, type, signal) {
  let response
  try {
    // 1. 将切歌导致的取消与下载失败分开处理。
    response = await lyricsHttp.get(url, { signal })
  } catch (error) {
    if (axios.isCancel(error) || error?.code === 'ERR_CANCELED') {
      throw new DOMException(error.message, 'AbortError')
    }
    throw error
  }

  const { status, data } = response
  if (status < 200 || status >= 300 || !data || typeof data.getReader !== 'function') {
    if (data && typeof data.cancel === 'function') {
      await data.cancel().catch(() => {})
    }
    throw new Error(`歌词读取失败（HTTP ${status}）。`)
  }

  // 2. 逐块累计字节并在超限时立即取消流，避免大文件完整进入内存。
  const reader = data.getReader()
  const decoder = new TextDecoder('utf-8', { fatal: true })
  let bytes = 0
  let text = ''
  try {
    while (true) {
      const chunk = await reader.read()
      if (chunk.done) {
        break
      }
      bytes += chunk.value.byteLength
      if (bytes > MAX_LYRIC_BYTES) {
        throw new Error('歌词超过 1 MiB。')
      }
      text += decoder.decode(chunk.value, { stream: true })
    }
    text += decoder.decode()
  } finally {
    await reader.cancel().catch(() => {})
    reader.releaseLock()
  }
  // 3. 完整解码后再按歌词格式解析。
  return parseLyrics(text, type)
}
