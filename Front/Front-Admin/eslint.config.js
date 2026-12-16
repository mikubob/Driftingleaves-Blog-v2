import { existsSync, readFileSync } from 'node:fs'
import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import prettier from 'eslint-plugin-prettier'
import globals from 'globals'

// 首次构建前也能直接检查源码。
const file = new URL('./.eslintrc-auto-import.json', import.meta.url)
const autoGlobals = existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')).globals : {}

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
      globals: {
        ...globals.browser,
        ...globals.node,
        ...autoGlobals,
        ElMessage: 'readonly',
        ElMessageBox: 'readonly',
        ElLoading: 'readonly',
        ElNotification: 'readonly'
      }
    },
    plugins: { prettier },
    rules: {
      'prettier/prettier': 'warn',
      'vue/multi-word-component-names': [
        'warn',
        {
          ignores: [
            'index',
            'Login',
            'Welcome',
            'Account',
            'Dashboard',
            'Articles',
            'Categories',
            'Comments',
            'Experiences',
            'Files',
            'Links',
            'Logs',
            'Menus',
            'Messages',
            'Music',
            'Permissions',
            'Roles',
            'Settings',
            'Skills',
            'Socials',
            'Subscriptions',
            'Tags',
            'Users',
            'Visitors'
          ]
        }
      ],
      'vue/no-setup-props-destructure': 'off',
      'no-undef': 'error'
    }
  }
]
