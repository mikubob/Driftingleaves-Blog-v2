<script setup>
/**
 * 图片上传与地址输入复合组件 - 统一提供缩略图预览、大图更换入口、URL 编辑与上传进度条
 * 组件仅负责本地选图、预览联动和状态呈现，实际文件上传逻辑通过 select 事件交由父组件实现。
 */
import { ref } from 'vue'
import { Camera } from '@element-plus/icons-vue'
import { fileAccept } from '@/api/file.js'
import FileUploadProgress from '@/components/form/FileUploadProgress.vue'
import ImagePreview from '@/components/media/ImagePreview.vue'

// 组件入参：字段标签、输入框类型、默认占位图标、权限/禁用/上传态及头像裁剪样式标记
defineProps({
  label: { type: String, required: true },
  type: { type: String, default: 'url' },
  fallbackIcon: { type: Object, required: true },
  canUpload: Boolean,
  disabled: Boolean,
  uploadDisabled: Boolean,
  uploading: Boolean,
  percentage: { type: Number, default: null },
  previewSrc: { type: String, default: undefined },
  isAvatar: Boolean,
})

// 双向绑定图片地址、选图事件及内部文件框/预览弹窗状态
const url = defineModel({ type: String, required: true })
const emit = defineEmits(['select'])
const input = ref(null)
const previewOpen = ref(false)

/**
 * 触发隐藏的文件选择器弹窗
 * 同时供缩略图角标按钮与大图预览中的「更换」按钮复用。
 *
 * @returns {void}
 */
function chooseFile() {
  input.value?.click()
}

/**
 * 处理用户选中的图片文件并通知父组件执行上传
 * 提取首个文件后清空原生输入框，允许重复选择同一文件，同时自动关闭大图预览灯箱。
 *
 * @param {Event} event 文件选择框 change 事件对象
 * @returns {void}
 */
function select(event) {
  const file = event.target.files[0]
  event.target.value = ''
  if (file) {
    previewOpen.value = false
    emit('select', file)
  }
}
</script>

<template>
  <div class="image-upload-field" :aria-busy="uploading">
    <input
      v-if="canUpload"
      ref="input"
      type="file"
      :accept="fileAccept.image"
      :disabled="disabled || uploadDisabled || uploading"
      hidden
      @change="select"
    />
    <div class="image-upload-row">
      <div class="image-upload-preview" :class="{ 'is-avatar': isAvatar }">
        <ImagePreview
          v-model:open="previewOpen"
          :src="previewSrc ?? url"
          :alt="label + '预览'"
          :image-name="isAvatar ? '头像' : '图片'"
          :can-replace="canUpload && !disabled"
          :replace-disabled="uploadDisabled"
          :uploading="uploading"
          class="image-upload-thumb"
          compact
          @replace="chooseFile"
        >
          <component :is="fallbackIcon" class="image-upload-placeholder" aria-hidden="true" />
        </ImagePreview>
        <button
          v-if="canUpload"
          type="button"
          class="image-upload-camera"
          :aria-label="`为${label}上传图片`"
          title="上传图片"
          :disabled="disabled || uploadDisabled || uploading"
          @click="chooseFile"
        >
          <Camera aria-hidden="true" />
        </button>
      </div>
      <label class="image-upload-label">
        {{ label }}
        <el-input v-model="url" :type="type" maxlength="2048" :disabled="disabled || uploading" />
      </label>
    </div>
    <FileUploadProgress v-if="uploading" :label="label" :percentage="percentage" />
  </div>
</template>

<style scoped>
.image-upload-field {
  display: grid;
  gap: 8px;
}

.image-upload-row {
  display: flex;
  align-items: center;
  gap: 16px;
}

.image-upload-preview {
  position: relative;
  flex: 0 0 64px;
  height: 64px;
}

.image-upload-preview .image-upload-thumb {
  display: grid;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  place-items: center;
  width: 100%;
  height: 100%;
  padding: 0;
  overflow: hidden;
  border-radius: 16px;
  background: var(--admin-bg);
}

.image-upload-thumb :deep(img) {
  width: 100%;
  height: 100%;
}

.is-avatar .image-upload-thumb :deep(img) {
  object-fit: cover;
}

.image-upload-placeholder {
  display: block;
  width: 24px;
  height: 24px;
}

.image-upload-thumb :deep(.image-preview-trigger:hover:not(:disabled, :focus-visible)) {
  outline: 1px solid var(--el-color-primary);
  outline-offset: -1px;
}

.image-upload-camera {
  position: absolute;
  right: 0;
  bottom: 0;
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 1px solid var(--admin-border);
  border-radius: 8px;
  background: var(--admin-card);
  color: var(--admin-text-2);
}

.image-upload-camera svg {
  display: block;
  width: 12px;
  height: 12px;
}

.image-upload-camera:hover:not(:disabled) {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary);
}

.image-upload-camera:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.image-upload-label {
  flex: 1;
  min-width: 0;
}

@supports (corner-shape: squircle) {
  .image-upload-preview .image-upload-thumb,
  .image-upload-camera {
    corner-shape: squircle;
  }
}
</style>
