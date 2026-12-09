<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElInput, ElMessage } from 'element-plus'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/message/style/css'
import { fileAccept, uploadDisplayImage } from '../fileUpload.js'
import { can } from '../session.js'
import FileUploadButton from './FileUploadButton.vue'
import FileUploadProgress from './FileUploadProgress.vue'
import ImagePreview from './ImagePreview.vue'

/** 编辑展示图片地址，头像场景点击头像打开大图预览与保存/更换操作。 */
const props = defineProps({
  label: { type: String, required: true },
  usage: { type: String, required: true },
  type: { type: String, default: 'url' },
  disabled: Boolean,
})
const url = defineModel({ type: String, required: true })
const uploading = defineModel('uploading', { type: Boolean, required: true })
const uploadPercentage = ref(null)
const avatarModalOpen = ref(false)
const savingAvatar = ref(false)
const avatarInput = ref(null)

const isAvatar = computed(() => props.usage === 'AVATAR')
const canUpload = computed(() => can('blog:file:upload') && !props.disabled)
const avatarSrc = computed(() => {
  const trimmed = (url.value || '').trim()
  if (!trimmed) return ''
  if (/^https?:\/\//i.test(trimmed) || trimmed.startsWith('/')) return trimmed
  return ''
})

async function upload(file) {
  if (props.disabled || uploading.value) {
    return
  }
  uploading.value = true
  try {
    url.value = await uploadDisplayImage(file, props.usage, (percentage) => {
      uploadPercentage.value = percentage
    })
    avatarModalOpen.value = false
    if (isAvatar.value) {
      ElMessage.success('头像已上传，保存资料后生效')
    }
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    uploadPercentage.value = null
    uploading.value = false
  }
}

function onAvatarFileChange(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (file) {
    void upload(file)
  }
}

/** 下载当前头像图片到本地。 */
async function saveAvatarImage() {
  if (!avatarSrc.value || savingAvatar.value) return
  savingAvatar.value = true
  try {
    const response = await fetch(avatarSrc.value)
    if (!response.ok) {
      throw new Error(`下载失败（HTTP ${response.status}）`)
    }
    const blob = await response.blob()
    const ext = blob.type.includes('png') ? 'png' : blob.type.includes('webp') ? 'webp' : 'jpg'
    const objectUrl = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = objectUrl
    link.download = `avatar.${ext}`
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(objectUrl)
    ElMessage.success('头像已开始保存')
  } catch {
    window.open(avatarSrc.value, '_blank', 'noopener,noreferrer')
  } finally {
    savingAvatar.value = false
  }
}

function onKeydown(event) {
  if (event.key === 'Escape' && avatarModalOpen.value) {
    avatarModalOpen.value = false
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div v-if="isAvatar" class="file-url-field avatar-field">
    <input
      ref="avatarInput"
      type="file"
      :accept="fileAccept.image"
      :disabled="!canUpload || uploading"
      hidden
      @change="onAvatarFileChange"
    />
    <div class="avatar-entry-row">
      <button
        type="button"
        class="avatar-trigger"
        :aria-label="canUpload ? '查看或更换头像' : '查看头像'"
        @click="avatarModalOpen = true"
      >
        <img v-if="avatarSrc" :src="avatarSrc" :alt="label" class="avatar-thumb" />
        <span v-else class="avatar-fallback" aria-hidden="true">
          <span class="iconfont icon-user" />
        </span>
        <span v-if="canUpload" class="avatar-camera-badge" aria-hidden="true">
          <svg viewBox="0 0 24 24" width="12" height="12" fill="none" stroke="currentColor" stroke-width="2">
            <path d="M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z" />
            <circle cx="12" cy="13" r="4" />
          </svg>
        </span>
      </button>
      <label class="avatar-url-label">
        {{ label }}
        <el-input v-model="url" :type="type" maxlength="2048" :disabled="disabled || uploading" />
      </label>
    </div>
    <FileUploadProgress v-if="uploading" :label="label" :percentage="uploadPercentage" />

    <Teleport to="body">
      <div
        v-if="avatarModalOpen"
        class="avatar-lightbox"
        role="dialog"
        aria-modal="true"
        aria-label="头像预览"
        @click.self="avatarModalOpen = false"
      >
        <button
          type="button"
          class="avatar-lightbox-close"
          aria-label="关闭头像预览"
          @click="avatarModalOpen = false"
        >
          <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2">
            <line x1="18" y1="6" x2="6" y2="18" />
            <line x1="6" y1="6" x2="18" y2="18" />
          </svg>
        </button>

        <div class="avatar-lightbox-stage">
          <img v-if="avatarSrc" :src="avatarSrc" :alt="label" class="avatar-lightbox-img" />
          <div v-else class="avatar-lightbox-empty">暂未设置头像</div>
        </div>

        <div class="avatar-lightbox-actions">
          <button
            v-if="avatarSrc"
            type="button"
            class="avatar-lightbox-btn"
            :disabled="savingAvatar || uploading"
            @click="saveAvatarImage"
          >
            <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2">
              <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
              <polyline points="7 10 12 15 17 10" />
              <line x1="12" y1="15" x2="12" y2="3" />
            </svg>
            <span>{{ savingAvatar ? '保存中…' : '保存头像' }}</span>
          </button>
          <button
            v-if="canUpload"
            type="button"
            class="avatar-lightbox-btn"
            :disabled="uploading || savingAvatar"
            @click="avatarInput?.click()"
          >
            <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2">
              <rect x="3" y="3" width="18" height="18" rx="2" ry="2" />
              <circle cx="8.5" cy="8.5" r="1.5" />
              <polyline points="21 15 16 10 5 21" />
            </svg>
            <span>{{ uploading ? '上传中…' : '更换头像' }}</span>
          </button>
        </div>
      </div>
    </Teleport>
  </div>

  <div v-else class="file-url-field">
    <div class="file-url-row" :aria-busy="uploading">
      <label>
        {{ label }}
        <el-input v-model="url" :type="type" maxlength="2048" :disabled="disabled || uploading" />
      </label>
      <FileUploadButton
        v-if="can('blog:file:upload')"
        kind="image"
        :disabled="disabled"
        :loading="uploading"
        @select="upload"
      >上传公开图片</FileUploadButton>
    </div>
    <FileUploadProgress v-if="uploading" :label="label" :percentage="uploadPercentage" />
    <ImagePreview :src="url" :alt="label + '预览'" />
  </div>
</template>

<style scoped>
.avatar-entry-row {
  display: flex;
  align-items: center;
  gap: 16px;
}

.avatar-trigger {
  position: relative;
  width: 64px;
  height: 64px;
  padding: 0;
  border-radius: 50%;
  border: 1px solid #e4e7ed;
  background: #f5f7fa;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.16s ease, border-color 0.16s ease;
}

.avatar-trigger:hover {
  border-color: var(--el-color-primary);
  transform: scale(1.03);
}

.avatar-thumb {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  object-fit: cover;
  display: block;
}

.avatar-fallback {
  color: var(--admin-text-3);
  font-size: 24px;
}

.avatar-camera-badge {
  position: absolute;
  right: -2px;
  bottom: -2px;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: #ffffff;
  border: 1px solid #e4e7ed;
  color: #52525b;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.avatar-url-label {
  flex: 1;
  min-width: 0;
}

.avatar-lightbox {
  position: fixed;
  inset: 0;
  z-index: 3000;
  background: rgba(0, 0, 0, 0.92);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: space-between;
  padding: 24px;
}

.avatar-lightbox-close {
  align-self: flex-start;
  width: 40px;
  height: 40px;
  border-radius: 50%;
  border: 0;
  background: rgba(255, 255, 255, 0.1);
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.avatar-lightbox-close:hover {
  background: rgba(255, 255, 255, 0.18);
}

.avatar-lightbox-stage {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 0;
  width: 100%;
  padding: 16px 0;
}

.avatar-lightbox-img {
  max-width: min(520px, 90vw);
  max-height: 64vh;
  object-fit: contain;
  border-radius: 12px;
}

.avatar-lightbox-empty {
  color: rgba(255, 255, 255, 0.65);
  font-size: 14px;
}

.avatar-lightbox-actions {
  display: flex;
  gap: 12px;
  width: 100%;
  max-width: 420px;
}

.avatar-lightbox-btn {
  flex: 1;
  height: 44px;
  padding: 0 16px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: #1c1c1e;
  color: #ffffff;
  font-size: 14px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  transition: background-color 0.16s ease;
}

.avatar-lightbox-btn:hover:not(:disabled) {
  background: #2c2c2e;
}

.avatar-lightbox-btn:disabled {
  opacity: 0.5;
}
</style>
