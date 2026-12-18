import { apiRoot, request } from '../utils/request.js'

export const resource = '/admin/files'
const UPLOAD_TIMEOUT_MS = 600000

/** 查询站内音频的内嵌信息和缓存版本。 */
export function getAudioMetadata(fileId, signal) {
  return request(`${resource}/${fileId}/audio-metadata`, { signal })
}

/** 使用音频缓存版本重新解析，返回最新信息和版本。 */
export function reparseAudioMetadata(fileId, revision, signal) {
  return request(`${resource}/${fileId}/audio-metadata/reparse`, {
    method: 'POST',
    revision,
    signal
  })
}

/**
 * 查询文件详情。
 * @param {string} id 记录ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/**
 * 批量删除文件。
 * @param {Object} body 提交字段
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/**
 * 提交附件表单并回传上传进度。
 * @param {FormData} body 附件表单
 * @param {Function} [onUploadProgress] 上传百分比回调
 * @returns {Promise<Object>} 响应数据和编辑版本
 */
export function uploadAttachment(body, onUploadProgress) {
  return request(resource, { method: 'POST', body, onUploadProgress, timeout: UPLOAD_TIMEOUT_MS })
}

export const fileAccept = {
  image: '.png,.jpg,.jpeg,.webp',
  audio: '.mp3,.wav,.ogg,.flac,.m4a,.aac,.opus',
  lyric: '.lrc,.txt,.json',
}

/**
 * 准备上传表单，文件内容仍由服务端校验。
 * @param {File} file 待上传文件
 * @param {string} kind 文件类型
 * @param {string} usage 文件用途
 * @returns {Object} 上传表单和扩展名
 */
function prepareUpload(file, kind, usage) {
  const extension = file.name.split('.').pop().toLowerCase()
  const actualKind = Object.keys(fileAccept).find((key) =>
    fileAccept[key].split(',').includes(`.${extension}`))
  if (!actualKind || (kind && actualKind !== kind)) {
    throw new Error('请选择 PNG/JPEG/WebP 图片、MP3/WAV/OGG/FLAC/M4A/AAC/Opus 音频或 LRC/TXT/JSON 歌词。')
  }
  const limit = { image: 10, audio: 128, lyric: 1 }[actualKind] * 1024 * 1024
  if (!file.size || file.size > limit) {
    throw new Error('文件不能为空；图片限 10 MiB、音频限 128 MiB、歌词限 1 MiB。')
  }
  const body = new FormData()
  body.append('file', file)
  if (usage) {
    body.append('usage', usage)
  }
  return { body, extension }
}

/**
 * 上传普通附件。
 * @param {File} file 待上传文件
 * @param {string} kind 文件类型
 * @param {string} usage 文件用途
 * @param {Function} [onUploadProgress] 上传百分比回调
 * @returns {Promise<Object>} 文件信息和扩展名
 */
export async function uploadFile(file, kind, usage, onUploadProgress) {
  const { body, extension } = prepareUpload(file, kind, usage)
  const { data } = await uploadAttachment(body, onUploadProgress)
  return { file: data, extension }
}

/**
 * 上传公开展示图片，返回可用于前台的地址。
 * @param {File} file 待上传文件
 * @param {string} usage 文件用途
 * @param {Function} [onUploadProgress] 上传百分比回调
 * @returns {Promise<string>} 公开图片地址
 */
export async function uploadDisplayImage(file, usage, onUploadProgress) {
  const { body } = prepareUpload(file, 'image', usage)
  const { data } = await request(`${resource}/display-images`, { method: 'POST', body, onUploadProgress, timeout: UPLOAD_TIMEOUT_MS })
  if (typeof data !== 'string' || !/^https?:\/\//i.test(data)) {
    throw new Error('未收到可用的图片地址，请在文件管理中检查上传结果。')
  }
  return data
}

/**
 * 生成私密文件读取地址。
 * @param {string} id 记录ID
 * @returns {string} 私密文件读取地址
 */
export function contentUrl(id) {
  return `${apiRoot}${resource}/${id}/content`
}

/** 生成保存到文章或音乐资料的公开附件路径，预览时再按权限转换。 */
export function publicContentUrl(fileId, articleId) {
  const owner = articleId ? `articles/${articleId}` : 'music'
  return `${apiRoot}/blog/${owner}/files/${fileId}/content`
}
