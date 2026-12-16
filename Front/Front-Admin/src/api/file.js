import { apiRoot, request } from '../utils/request.js'

export const resource = '/admin/files'

/** 查询文件详情。 */
export function getDetail(id, signal) {
  return request(`${resource}/${id}`, { signal })
}

/** 批量删除文件。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}

/** 提交附件表单并回传上传进度。 */
export function uploadAttachment(body, onUploadProgress) {
  return request(resource, { method: 'POST', body, onUploadProgress })
}

export const fileAccept = {
  image: '.png,.jpg,.jpeg,.webp',
  audio: '.mp3,.wav,.ogg,.flac',
  lyric: '.lrc,.txt,.json',
}

/** 准备上传表单，文件内容仍由服务端校验。 */
function prepareUpload(file, kind, usage) {
  const extension = file.name.split('.').pop().toLowerCase()
  const actualKind = Object.keys(fileAccept).find((key) =>
    fileAccept[key].split(',').includes(`.${extension}`))
  if (!actualKind || (kind && actualKind !== kind)) {
    throw new Error('请选择 PNG/JPEG/WebP 图片、MP3/WAV/OGG/FLAC 音频或 LRC/TXT/JSON 歌词。')
  }
  const limit = { image: 10, audio: 60, lyric: 1 }[actualKind] * 1024 * 1024
  if (!file.size || file.size > limit) {
    throw new Error('文件不能为空；图片限 10 MiB、音频限 60 MiB、歌词限 1 MiB。')
  }
  const body = new FormData()
  body.append('file', file)
  if (usage) {
    body.append('usage', usage)
  }
  return { body, extension }
}

/** 上传普通附件。 */
export async function uploadFile(file, kind, usage, onUploadProgress) {
  const { body, extension } = prepareUpload(file, kind, usage)
  const { data } = await uploadAttachment(body, onUploadProgress)
  return { file: data, extension }
}

/** 上传公开展示图片，返回可用于前台的地址。 */
export async function uploadDisplayImage(file, usage, onUploadProgress) {
  const { body } = prepareUpload(file, 'image', usage)
  const { data } = await request(`${resource}/display-images`, { method: 'POST', body, onUploadProgress })
  if (typeof data !== 'string' || !/^https?:\/\//i.test(data)) {
    throw new Error('未收到可用的图片地址，请在文件管理中检查上传结果。')
  }
  return data
}

/** 生成私密文件读取地址。 */
export function contentUrl(id) {
  return `${apiRoot}${resource}/${id}/content`
}
