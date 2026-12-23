<script setup>
/**
 * 图片缩略预览组件 - 统一渲染外链图片与需鉴权的后台站内附件，并支持点击放大查看灯箱
 * 自动区分普通图片地址与后台私密文件接口，对站内图片按需拉取并回收临时 Object URL（外部传入的 objectUrl 由调用方负责释放）。
 */
import { computed, onWatcherCleanup, ref, watch } from 'vue'
import { getImage } from '@/utils/request.js'
import { imagePreviewSource } from '@/utils/markdown.js'
import ImageLightbox from '@/components/media/ImageLightbox.vue'

// 组件入参：图片原地址、替代文本、紧凑模式、外部预生成 objectUrl 及灯箱替换操作配置
const props = defineProps({
  src: { type: String, default: '' },
  alt: { type: String, default: '图片预览' },
  compact: { type: Boolean, default: false },
  objectUrl: { type: String, default: '' },
  imageName: { type: String, default: '图片' },
  canReplace: Boolean,
  replaceDisabled: Boolean,
  uploading: Boolean,
})

// 对外事件与预览内部状态：实际渲染地址、加载错误、图片就绪态及灯箱显隐双向绑定
const emit = defineEmits(['replace'])
const imageUrl = ref('')
const error = ref('')
const loaded = ref(false)
const open = defineModel('open', { type: Boolean, default: false })

// 解析最终图片来源：优先采用外部传入的 objectUrl，否则经 markdown 工具规范化预览地址
const source = computed(() => props.objectUrl || imagePreviewSource(props.src))

// 监听图片来源变化：外链直接交由浏览器加载，后台私密文件通过带鉴权请求转临时 URL
watch(source, async (value) => {
  // 1. 切换图片源时重置灯箱、加载状态与错误文案
  open.value = false
  loaded.value = false
  imageUrl.value = ''
  error.value = ''
  if (!value) {
    return
  }

  // 2. 非后台鉴权路径直接作为 img 的 src 使用
  if (!/^\/api\/v1\/admin\/(?:files|articles)\//.test(value)) {
    imageUrl.value = value
    return
  }

  // 3. 站内附件走后台会话鉴权拉取，并在源变化或组件卸载时中止请求并回收临时 URL
  const controller = new AbortController()
  let objectUrl = ''
  onWatcherCleanup(() => {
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
 * 处理图片加载失败回调
 * 自动收起灯箱、重置就绪态并向用户展示统一的地址或权限排查提示。
 *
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
      <img :src="imageUrl" :alt="alt" referrerpolicy="strict-origin-when-cross-origin" @load="loaded = true" @error="onImageError" />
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
