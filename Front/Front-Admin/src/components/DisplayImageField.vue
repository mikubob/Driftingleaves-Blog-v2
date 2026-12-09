<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { Briefcase, Link, Picture, User } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import { uploadDisplayImage } from '../fileUpload.js'
import { can } from '../session.js'
import ImageUploadField from './ImageUploadField.vue'

/** 编辑展示图片地址，头像场景点击头像打开大图预览与保存/更换操作。 */
const props = defineProps({
  label: { type: String, required: true },
  usage: { type: String, required: true },
  type: { type: String, default: 'url' },
  fallbackIcon: { type: Object, default: null },
  disabled: Boolean,
})
const url = defineModel({ type: String, required: true })
const uploading = defineModel('uploading', { type: Boolean, required: true })
const uploadPercentage = ref(null)
const avatarModalOpen = ref(false)
const savingAvatar = ref(false)
const imageField = ref(null)

const usageIcons = { AVATAR: User, LINK_AVATAR: Link, EXPERIENCE_LOGO: Briefcase }
const placeholderIcon = computed(() => props.fallbackIcon || usageIcons[props.usage] || Picture)
const isAvatar = computed(() => props.usage === 'AVATAR')
const canUpload = computed(() => can('blog:file:upload'))
const avatarSrc = computed(() => {
  const trimmed = (url.value || '').trim()
  if (!trimmed) return ''
  if (/^https?:\/\//i.test(trimmed) || trimmed.startsWith('/')) return trimmed
  return ''
})

async function upload(file) {
  if (!canUpload.value || props.disabled || uploading.value) {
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
  <ImageUploadField
    ref="imageField"
    v-model="url"
    :label="label"
    :type="type"
    :fallback-icon="placeholderIcon"
    :can-upload="canUpload"
    :disabled="disabled"
    :uploading="uploading"
    :percentage="uploadPercentage"
    :previewable="isAvatar"
    @select="upload"
    @preview="avatarModalOpen = true"
  />

  <Teleport v-if="isAvatar" to="body">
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
          v-if="canUpload && !disabled"
          type="button"
          class="avatar-lightbox-btn"
          :disabled="uploading || savingAvatar"
          @click="imageField?.chooseFile()"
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
</template>

<style scoped>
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
