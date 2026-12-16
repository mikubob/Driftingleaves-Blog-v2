<script setup>
import { computed, ref } from 'vue'
import { Briefcase, Link, Picture, User } from '@element-plus/icons-vue'
import { uploadDisplayImage } from '@/api/file.js'
import { can } from '@/stores/session.js'
import ImageUploadField from '@/components/form/ImageUploadField.vue'

/** 编辑展示图片地址并上传公开展示图片。 */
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

const usageIcons = { AVATAR: User, LINK_AVATAR: Link, EXPERIENCE_LOGO: Briefcase }
const placeholderIcon = computed(() => props.fallbackIcon || usageIcons[props.usage] || Picture)
const isAvatar = computed(() => props.usage === 'AVATAR')
const canUpload = computed(() => can('blog:file:upload'))

/**
 * 上传所选文件。
 * @param {File} file 待上传文件
 * @returns {Promise<void>}
 */
async function upload(file) {
  if (!canUpload.value || props.disabled || uploading.value) {
    return
  }
  uploading.value = true
  try {
    url.value = await uploadDisplayImage(file, props.usage, (percentage) => {
      uploadPercentage.value = percentage
    })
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
</script>

<template>
  <ImageUploadField
    v-model="url"
    :label="label"
    :type="type"
    :fallback-icon="placeholderIcon"
    :can-upload="canUpload"
    :disabled="disabled"
    :uploading="uploading"
    :percentage="uploadPercentage"
    :is-avatar="isAvatar"
    @select="upload"
  />
</template>
