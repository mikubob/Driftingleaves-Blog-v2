<script setup>
/**
 * 博客登录
 * 登录后检查回跳地址，目标无效或指向登录流程时进入个人中心。
 */
import { watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { session } from '@/stores/session.js'
import AuthForm from '@/components/auth/AuthForm.vue'
const route = useRoute()
const router = useRouter()

/** 只允许返回站内业务页，排除外部地址和可能触发循环跳转的授权入口。 */
function authenticated() {
  const target = route.query.redirect
  if (typeof target === 'string' && /^\/(?!\/)/.test(target) && !target.includes('\\')
    && !target.startsWith('/login') && !target.startsWith('/oauth/')) {
    router.replace(target)
  } else {
    router.replace('/account')
  }
}

watch(() => session.user?.userId, (userId) => {
  if (userId) {
    authenticated()
  }
}, { immediate: true })
</script>

<template>
  <section class="panel auth-panel">
    <h2>账号登录</h2>
    <div v-if="session.user">
      <p>已登录为 {{ session.user.nickname }}。</p>
      <router-link to="/account" class="button primary">进入个人中心 →</router-link>
    </div>
    <AuthForm v-else />
  </section>
</template>
