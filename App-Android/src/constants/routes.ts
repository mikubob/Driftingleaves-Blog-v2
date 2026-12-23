/**
 * 移动端路由
 * 统一工作台和各管理页的跳转路径，动态入口通过组件名定位。
 */
import type { Href } from 'expo-router';

// 分组首页在运行时匹配 /，SDK 58 的路由类型会把它列为 /(tabs)/index。
export const DASHBOARD_HREF = '/' as Href;
export const CATEGORIES_HREF = '/categories' as Href;
export const TAGS_HREF = '/tags' as Href;
export const LINKS_HREF = '/links' as Href;
export const FILES_HREF = '/files' as Href;
export const MUSIC_HREF = '/music' as Href;
export const SUBSCRIPTIONS_HREF = '/subscriptions' as Href;
export const CONFIGS_HREF = '/configs' as Href;
export const OWNER_PROFILE_HREF = '/owner-profile' as Href;
export const SOCIALS_HREF = '/socials' as Href;
export const EXPERIENCES_HREF = '/experiences' as Href;
export const SKILLS_HREF = '/skills' as Href;
export const STATISTICS_HREF = '/statistics' as Href;
export const VISITORS_HREF = '/visitors' as Href;
export const PAGE_VIEWS_HREF = '/page-views' as Href;

/** 构造已登记管理页入口链接，供工作台与深链解析共用。 */
export function managePageHref(component: string): Href {
  return { pathname: '/manage', params: { component } } as unknown as Href;
}
