<script setup>
import { computed, ref, watch } from 'vue'
import { getImage } from '@/utils/request.js'
import { imagePreviewSource } from '@/utils/imagePreviewSource.mjs'
import ImageLightbox from '@/components/media/ImageLightbox.vue'

/** 预览外链图片和后台附件，调用方提供的 objectUrl 由调用方释放。 */
const props = defineProps({
  src: { type: String, default: '' },
  alt: { type: String, default: '图片预览' },
  compact: { type: Boolean, default: false },
  allowRelative: { type: Boolean, default: true },
  objectUrl: { type: String, default: '' },
  imageName: { type: String, default: '图片' },
  canReplace: Boolean,
  replaceDisabled: Boolean,
  uploading: Boolean,
})
const emit = defineEmits(['replace'])
const imageUrl = ref('')
const error = ref('')
const loaded = ref(false)
const open = defineModel('open', { type: Boolean, default: false })
const source = computed(() => props.objectUrl || imagePreviewSource(props.src, props.allowRelative))

watch(source, async (value, previous, onCleanup) => {
  open.value = false
  loaded.value = false
  imageUrl.value = ''
  error.value = ''
  if (!value) {
    return
  }
  if (!/^\/api\/v1\/admin\/(?:files|articles)\//.test(value)) {
    imageUrl.value = value
    return
  }

  // 站内附件通过现有接口携带 Token，外链直接由浏览器加载。
  const controller = new AbortController()
  let objectUrl = ''
  onCleanup(() => {
    controller.abort()
    if (objectUrl) {
      URL.revokeObjectURL(objectUrl)
    }
  })
  try {
    const url = await getImage(value, controller.signal)
    if (controller.signal.aborted) {
      URL.revokeObjectURL(url)
      return
    }
    objectUrl = url
    imageUrl.value = url
  } catch (failure) {
    if (!controller.signal.aborted) {
      error.value = failure.message
    }
  }
}, { immediate: true })

/**
 * 标记图片加载失败。
 * @returns {void}
 */
function onImageError() {
  open.value = false
  loaded.value = false
  error.value = '图片加载失败，请检查地址或访问权限。'
}
</script>

<template>
  <span v-if="source || $slots.default" :class="['image-preview', { 'is-compact': compact }]">
    <button
      v-if="imageUrl && !error"
      :key="imageUrl"
      type="button"
      class="image-preview-trigger"
      :aria-label="`查看大图：${alt}`"
      aria-haspopup="dialog"
      :disabled="!loaded"
      @click="open = true"
    >
      <img :src="imageUrl" :alt="alt" @load="loaded = true" @error="onImageError" />
    </button>
    <span v-else-if="source" role="status" :aria-label="error || '图片加载中…'" :title="error || '图片加载中…'">
      {{ compact ? (error ? '!' : '…') : error || '图片加载中…' }}
    </span>
    <slot v-else />
    <Teleport v-if="open" to="body">
      <ImageLightbox
        :src="imageUrl"
        :alt="alt"
        :image-name="imageName"
        :can-replace="canReplace"
        :replace-disabled="replaceDisabled"
        :uploading="uploading"
        @close="open = false"
        @replace="emit('replace')"
        @image-error="onImageError"
      />
    </Teleport>
  </span>
</template>

<style scoped>
.image-preview {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 128px;
  max-width: 100%;
  height: 96px;
  padding: 8px;
  border: 1px solid var(--admin-border);
  border-radius: 8px;
  background: var(--admin-hover);
  color: var(--admin-text-3);
  font-size: 12px;
  text-align: center;
  overflow-wrap: anywhere;
}

.image-preview.is-compact {
  display: inline-flex;
  vertical-align: middle;
  width: 36px;
  height: 36px;
  padding: 2px;
  border-radius: 8px;
}

.image-preview-trigger {
  display: grid;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  place-items: center;
  width: 100%;
  height: 100%;
  min-height: 0;
  padding: 0;
  border: 0;
  border-radius: inherit;
  background: transparent;
}

.image-preview-trigger:not(:disabled) {
  cursor: zoom-in;
}

.image-preview-trigger:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}

.image-preview-trigger img {
  display: block;
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}
</style>
