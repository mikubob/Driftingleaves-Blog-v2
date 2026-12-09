<script setup>
import { ref } from 'vue'
import { Camera } from '@element-plus/icons-vue'
import { ElInput } from 'element-plus'
import 'element-plus/es/components/input/style/css'
import { fileAccept } from '../fileUpload.js'
import FileUploadProgress from './FileUploadProgress.vue'
import ImagePreview from './ImagePreview.vue'

/** 编辑图片地址并选择图片，上传和大图预览由调用方处理。 */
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
  previewable: Boolean,
})
const url = defineModel({ type: String, required: true })
const emit = defineEmits(['select', 'preview'])
const input = ref(null)

function chooseFile() {
  input.value?.click()
}

function select(event) {
  const file = event.target.files[0]
  event.target.value = ''
  if (file) {
    emit('select', file)
  }
}

defineExpose({ chooseFile })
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
      <div class="image-upload-preview" :class="{ 'is-avatar': previewable }">
        <ImagePreview
          :src="previewSrc ?? url"
          :alt="label + '预览'"
          :allow-relative="previewable"
          class="image-upload-thumb"
          compact
        >
          <component :is="fallbackIcon" class="image-upload-placeholder" aria-hidden="true" />
        </ImagePreview>
        <button
          v-if="previewable"
          type="button"
          class="image-upload-open"
          aria-label="查看头像"
          @click="emit('preview')"
        />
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

.image-upload-open {
  position: absolute;
  inset: 0;
  padding: 0;
  border: 1px solid transparent;
  border-radius: 16px;
  background: transparent;
}

.image-upload-open:hover {
  border-color: var(--el-color-primary);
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
  .image-upload-open,
  .image-upload-camera {
    corner-shape: squircle;
  }
}
</style>
