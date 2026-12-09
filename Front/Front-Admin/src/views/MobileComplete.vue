<script setup>
/** 手机授权回跳兜底页，清除地址栏中的临时回跳参数并提示返回 Android 管理端。 */
import { ElResult } from 'element-plus'
import 'element-plus/es/components/result/style/css'

// 未安装 App 或系统未放行链接时，不在网页保留授权结果。
history.replaceState(history.state, '', location.pathname)
</script>

<template>
  <main class="center-page">
    <el-result icon="info" title="请回到 Android 管理端"
      sub-title="如果应用没有打开，请检查该应用的「打开支持的链接」设置，再从应用重新发起。" />
  </main>
</template>
