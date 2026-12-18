<script setup>
import { useFormError } from '@/composables/useFormError.js'
import { useLatestRequest } from '@/composables/useLatestRequest.js'
import * as profileApi from '@/api/profile.js'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import { onMounted, reactive, ref } from 'vue'
import { can } from '@/stores/session.js'
import { nullable } from '@/utils/form.js'
import RequestError from '@/components/common/RequestError.vue'

const { formError, reportFormError } = useFormError()

const form = reactive({
  nickname: '',
  tagline: '',
  description: '',
  avatar: '',
  website: '',
  publicEmail: '',
  githubUrl: '',
  location: '',
})
const { run, loading, error } = useLatestRequest()
const saving = ref(false)
const uploading = ref(false)
const revision = ref('')

/**
 * 加载站长资料与编辑版本。
 * @returns {Promise<void>}
 */
function load() {
  formError.value = ''
  return run(profileApi.getProfile, (result) => {
    revision.value = result.revision
    // 未配置时接口返回 null，但仍须保留空资源的版本。
    if (result.data) {
      const data = result.data
      Object.assign(form, {
        nickname: data.nickname,
        tagline: data.tagline,
        description: data.description || '',
        avatar: data.avatar || '',
        website: data.website || '',
        publicEmail: data.publicEmail || '',
        githubUrl: data.githubUrl || '',
        location: data.location || '',
      })
    }
  })
}

/**
 * 保存站长资料。
 * @returns {Promise<void>}
 */
async function save() {
  if (loading.value || error.value || saving.value || uploading.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    // 1. 随编辑字段提交加载时取得的版本。
    const result = await profileApi.saveProfile({
      nickname: form.nickname,
      tagline: form.tagline,
      description: nullable(form.description),
      avatar: nullable(form.avatar),
      website: nullable(form.website),
      publicEmail: nullable(form.publicEmail),
      githubUrl: nullable(form.githubUrl),
      location: nullable(form.location),
    }, revision.value)
    // 2. 用保存响应中的版本继续编辑。
    revision.value = result.revision
    ElMessage.success('站长资料已保存')
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}
onMounted(load)
</script>

<template>
  <section v-loading="loading">
    <div class="page-header">
      <div class="title-with-tip">
        <h1>站长资料</h1>
        <el-tooltip content="填写的资料将公开显示在首页、博客侧栏和简历页" placement="right">
          <button type="button" class="inline-info-btn" aria-label="站长资料展示范围说明">
            <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2">
              <circle cx="12" cy="12" r="10" />
              <line x1="12" y1="16" x2="12" y2="12" />
              <line x1="12" y1="8" x2="12.01" y2="8" />
            </svg>
          </button>
        </el-tooltip>
      </div>
    </div>
    <RequestError :message="error" @retry="load" />
    <el-card v-if="!error" shadow="never">
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <div class="form-row">
          <label>
            公开昵称
            <el-input v-model="form.nickname" required maxlength="64" />
          </label>
          <label>
            一句话介绍
            <el-input v-model="form.tagline" maxlength="100" />
          </label>
        </div>
        <label>
          公开简介
          <el-input v-model="form.description" type="textarea" :rows="4" maxlength="500" />
        </label>
        <DisplayImageField
          usage="AVATAR"
          v-model="form.avatar"
          v-model:uploading="uploading"
          label="公开头像"
          :disabled="saving || !can('site:ownerProfile:update', true)"
        />
        <div class="form-row">
          <label>
            个人网站
            <el-input v-model="form.website" type="url" maxlength="2048" />
          </label>
          <label>
            GitHub 主页
            <el-input v-model="form.githubUrl" type="url" maxlength="2048" />
          </label>
        </div>
        <div class="form-row">
          <label>
            自愿公开的联系邮箱
            <el-input v-model="form.publicEmail" type="email" maxlength="254" />
          </label>
          <label>
            所在地
            <el-input v-model="form.location" maxlength="100" />
          </label>
        </div>
        <div>
          <el-button
            v-if="can('site:ownerProfile:update', true)"
            type="primary"
            native-type="submit"
            :loading="saving"
            :disabled="uploading"
          >
            保存站长资料
          </el-button>
        </div>
      </form>
    </el-card>
  </section>
</template>
