/**
 * 菜单导航测试
 * 对照网页端核对页面登记，验证隐藏菜单、未授权深链及未知组件的处理。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'

import { pageRegistry as webPageRegistry } from '../../Front/Front-Admin/src/router/navigation.js'
import {
  allowedPages,
  canAccessComponent,
  isComponentVisible,
  pageRegistry,
  resolveAccessiblePage,
  visibleMenuGroups,
  visibleMenuPages,
} from '../src/session/navigation.ts'

test('本地登记表与网页端 22 个页面组件和权限限制完全一致', () => {
  const webKeys = Object.keys(webPageRegistry).sort()
  const appKeys = Object.keys(pageRegistry).sort()
  assert.equal(appKeys.length, 22)
  assert.deepEqual(appKeys, webKeys)

  for (const key of webKeys) {
    assert.equal(pageRegistry[key].implemented, true, key)
    assert.equal(pageRegistry[key].permission, webPageRegistry[key].permission)
    assert.equal(Boolean(pageRegistry[key].all), Boolean(webPageRegistry[key].all))
  }
})

test('区分菜单可见与页面可访问：隐藏页允许深链打开，未知组件和按钮节点全部拒绝', () => {
  const menus = [
    {
      menuId: '100',
      menuCode: 'content',
      menuName: '内容管理',
      menuType: 'D',
      path: '/content',
      component: 'Layout',
      isVisible: 1,
      status: 1,
      children: [
        {
          menuId: '110',
          menuCode: 'article',
          menuName: '文章管理',
          menuType: 'M',
          path: '/content/articles',
          component: 'content/article/index',
          isVisible: 1,
          status: 1,
          children: [
            {
              menuId: '1011',
              menuCode: 'blog:article:create',
              menuName: '新建文章按钮',
              menuType: 'B',
              path: '/content/articles/new',
              component: 'content/article/index',
              isVisible: 0,
              status: 1,
              children: [],
            },
          ],
        },
        {
          menuId: '120',
          menuCode: 'category',
          menuName: '分类管理',
          menuType: 'M',
          path: '/content/categories',
          component: 'content/category/index',
          isVisible: 0,
          status: 1,
          children: [],
        },
        {
          menuId: '170',
          menuCode: 'message',
          menuName: '留言管理',
          menuType: 'M',
          path: '/content/messages',
          component: 'content/message/index',
          isVisible: 1,
          status: 1,
          children: [],
        },
        {
          menuId: '999',
          menuCode: 'unknown',
          menuName: '未知页面',
          menuType: 'M',
          path: '/content/unknown',
          component: 'content/unknown/index',
          isVisible: 1,
          status: 1,
          children: [],
        },
      ],
    },
    {
      menuId: '200',
      menuCode: 'system',
      menuName: '系统管理',
      menuType: 'D',
      path: '/system',
      component: 'Layout',
      isVisible: 1,
      status: 1,
      children: [
        {
          menuId: '210',
          menuCode: 'user',
          menuName: '用户管理',
          menuType: 'M',
          path: '/system/users',
          component: 'system/user/index',
          isVisible: 1,
          status: 0,
          children: [],
        },
      ],
    },
  ]

  const capabilities = {
    roleCodes: ['editor'],
    permissionCodes: ['blog:article:query', 'blog:category:query', 'blog:message:query', 'sys:user:query'],
    dataScopes: {
      'blog:article:query': 'SELF',
      'blog:category:query': 'ALL',
      'blog:message:query': 'SELF',
      'sys:user:query': 'ALL',
    },
  }

  // 可访问：文章（可见）、分类（隐藏但已授权）；留言因缺 ALL 被拒，用户因 status=0 被拒，未知组件和按钮被拒。
  const accessible = allowedPages(menus, capabilities).map((item) => item.component)
  assert.deepEqual(accessible, ['content/article/index', 'content/category/index'])

  // 菜单可见：仅文章可见；分类隐藏不进入菜单可见列表。
  const visible = visibleMenuPages(menus, capabilities).map((item) => item.component)
  assert.deepEqual(visible, ['content/article/index'])

  assert.equal(canAccessComponent(menus, capabilities, 'content/category/index'), true)
  assert.equal(isComponentVisible(menus, capabilities, 'content/category/index'), false)

  // 隐藏页支持按组件名和站内路径深链打开。
  assert.equal(
    resolveAccessiblePage(menus, capabilities, { component: 'content/category/index' })?.component,
    'content/category/index',
  )
  assert.equal(
    resolveAccessiblePage(menus, capabilities, { path: '/content/categories' })?.component,
    'content/category/index',
  )

  // 未知组件、按钮路径、协议相对路径、ALL 不足与禁用菜单全部拒绝。
  assert.equal(resolveAccessiblePage(menus, capabilities, { component: 'content/unknown/index' }), null)
  assert.equal(resolveAccessiblePage(menus, capabilities, { path: '/content/articles/new' }), null)
  assert.equal(resolveAccessiblePage(menus, capabilities, { path: '//evil.example/x' }), null)
  assert.equal(resolveAccessiblePage(menus, capabilities, { component: 'content/message/index' }), null)
  assert.equal(resolveAccessiblePage(menus, capabilities, { component: 'system/user/index' }), null)

  // 空组自动隐藏：只有内容管理组有可见项。
  const groups = visibleMenuGroups(menus, capabilities)
  assert.deepEqual(
    groups.map((group) => ({ key: group.key, items: group.items.map((item) => item.component) })),
    [{ key: 'content', items: ['content/article/index'] }],
  )
})
