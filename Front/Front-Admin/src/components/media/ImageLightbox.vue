<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { downloadImage } from '@/utils/request.js'

/** 查看已加载的原图，下载图片或打开上传入口。 */
const props = defineProps({
  src: { type: String, required: true },
  alt: { type: String, required: true },
  imageName: { type: String, required: true },
  canReplace: Boolean,
  replaceDisabled: Boolean,
  uploading: Boolean,
})
const emit = defineEmits(['close', 'replace', 'image-error'])
const dialog = ref(null)
const saving = ref(false)
const openOriginal = ref(false)

onMounted(() => dialog.value.showModal())
const controller = new AbortController()
onBeforeUnmount(() => {
  controller.abort()
  dialog.value.close()
})

/**
 * 保存当前预览图片。
 * @returns {Promise<void>}
 */
async function saveImage() {
  if (saving.value || props.uploading) {
    return
  }
  saving.value = true
  try {
    // 1. 按响应类型推断保存时的扩展名。
    const blob = await downloadImage(props.src, controller.signal)
    if (controller.signal.aborted) {
      return
    }
    let extension = blob.type.startsWith('image/') ? blob.type.slice(6).split('+')[0] : ''
    if (extension === 'jpeg') {
      extension = 'jpg'
    }
    const name = props.imageName === '头像' ? 'avatar' : 'image'
    // 2. 通过临时链接下载，触发后立即释放地址。
    const objectUrl = URL.createObjectURL(blob)
    try {
      const link = document.createElement('a')
      link.href = objectUrl
      link.download = extension ? `${name}.${extension}` : name
      link.click()
    } finally {
      URL.revokeObjectURL(objectUrl)
    }
    if (dialog.value) {
      ElMessage.success({ message: `${props.imageName}已开始保存`, appendTo: dialog.value })
    }
  } catch {
    if (!controller.signal.aborted) {
      openOriginal.value = true
      ElMessage.error({ message: '图片保存失败，请打开原图后手动保存。', appendTo: dialog.value })
    }
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <dialog
    ref="dialog"
    class="image-lightbox"
    :aria-label="alt"
    @click.self="emit('close')"
    @keydown.esc.stop
    @close="emit('close')"
  >
    <button
      type="button"
      class="image-lightbox-close"
      :aria-label="`关闭${imageName}预览`"
      autofocus
      @click="emit('close')"
    >
      <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
        <line x1="18" y1="6" x2="6" y2="18" />
        <line x1="6" y1="6" x2="18" y2="18" />
      </svg>
    </button>

    <div class="image-lightbox-stage" @click.self="emit('close')">
      <img :src="src" :alt="alt" class="image-lightbox-img" referrerpolicy="strict-origin-when-cross-origin" @error="emit('image-error')" />
    </div>

    <div class="image-lightbox-actions">
      <button
        v-if="!openOriginal"
        type="button"
        class="image-lightbox-btn"
        :disabled="saving || uploading"
        @click="saveImage"
      >
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
          <polyline points="7 10 12 15 17 10" />
          <line x1="12" y1="15" x2="12" y2="3" />
        </svg>
        <span>{{ saving ? '保存中…' : `保存${imageName}` }}</span>
      </button>
      <a v-else :href="src" target="_blank" rel="noopener noreferrer" class="image-lightbox-btn">
        打开原图
      </a>
      <button
        v-if="canReplace"
        type="button"
        class="image-lightbox-btn"
        :disabled="replaceDisabled || uploading || saving"
        @click="emit('replace')"
      >
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <rect x="3" y="3" width="18" height="18" rx="2" ry="2" />
          <circle cx="8.5" cy="8.5" r="1.5" />
          <polyline points="21 15 16 10 5 21" />
        </svg>
        <span>{{ uploading ? '上传中…' : `更换${imageName}` }}</span>
      </button>
    </div>
  </dialog>
</template>

<style scoped>
.image-lightbox {
  position: fixed;
  inset: 0;
  width: 100%;
  height: 100%;
  max-width: none;
  max-height: none;
  margin: 0;
  box-sizing: border-box;
  border: 0;
  background: rgba(0, 0, 0, 0.92);
  flex-direction: column;
  align-items: center;
  justify-content: space-between;
  padding: 24px;
}

.image-lightbox[open] {
  display: flex;
}

.image-lightbox::backdrop {
  background: transparent;
}

.image-lightbox-close {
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

.image-lightbox-close:hover {
  background: rgba(255, 255, 255, 0.18);
}

.image-lightbox-stage {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 0;
  width: 100%;
  padding: 16px 0;
}

.image-lightbox-img {
  max-width: min(520px, 90vw);
  max-height: 64vh;
  object-fit: contain;
  border-radius: 12px;
}

.image-lightbox-actions {
  display: flex;
  gap: 12px;
  width: 100%;
  max-width: 420px;
}

.image-lightbox-btn {
  flex: 1;
  box-sizing: border-box;
  height: 44px;
  padding: 0 16px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: #1c1c1e;
  color: #ffffff;
  font-size: 14px;
  font-weight: 500;
  text-decoration: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  transition: background-color 0.16s ease;
}

.image-lightbox-btn:hover:not(:disabled) {
  background: #2c2c2e;
}

.image-lightbox-btn:disabled {
  opacity: 0.5;
}

@supports (corner-shape: squircle) {
  .image-lightbox-img,
  .image-lightbox-btn {
    corner-shape: squircle;
  }
}
</style>
