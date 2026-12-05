import type { Href } from 'expo-router';

// 分组首页在运行时匹配 /，SDK 58 的路由类型会把它列为 /(tabs)/index。
export const DASHBOARD_HREF = '/' as Href;
