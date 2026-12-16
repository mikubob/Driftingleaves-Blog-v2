import { existsSync, readFileSync } from 'node:fs'
import js from '@eslint/js'
import prettier from 'eslint-plugin-prettier'
import pluginVue from 'eslint-plugin-vue'
import globals from 'globals'

// 首次构建前可能还没有自动导入清单。
const importsFile = new URL('./.eslintrc-auto-import.json', import.meta.url)
const autoGlobals = existsSync(importsFile)
  ? JSON.parse(readFileSync(importsFile, 'utf8')).globals
  : {}

export default [
  {
    ignores: [
      '**/dist/**',
      '**/coverage/**',
      '**/output/**',
      '**/.playwright-cli/**',
      '**/auto-imports.d.ts',
      '**/components.d.ts'
    ]
  },
  js.configs.recommended,
  ...pluginVue.configs['flat/essential'],
  {
    files: ['**/*.{js,mjs,vue}'],
    languageOptions: {
      globals: { ...globals.browser, ...globals.node, ...autoGlobals }
    },
    plugins: { prettier },
    rules: {
      'prettier/prettier': 'warn',
      'vue/multi-word-component-names': ['warn', { ignores: ['index', 'App'] }],
      'vue/no-setup-props-destructure': 'off',
      'no-undef': 'error'
    }
  }
]
