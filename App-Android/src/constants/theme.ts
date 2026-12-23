/**
 * 移动端主题
 * 定义明暗模式下的语义颜色和通用组件的尺寸。
 */
import { Platform, type ViewStyle } from 'react-native';

/** 浅色与深色主题色板，与 Web 管理端及移动端规范保持一致。 */
export const Colors = {
  light: {
    isDark: false,
    text: '#18181b',
    textSecondary: '#52525b',
    textMuted: '#6b6b74',
    textOnPrimary: '#ffffff',
    action: '#18181b',
    actionText: '#ffffff',
    toastBackground: '#1e232d',
    toastText: '#f8fafc',
    toastBorder: 'rgba(255,255,255,0.08)',
    primarySoft: 'rgba(24,24,27,0.07)',
    background: '#f5f7fa',
    backgroundElement: '#f2f4f7',
    backgroundSelected: '#edf1f5',
    selectionBorder: '#b0bac5',
    selectionIndicator: '#586574',
    selectionCheck: '#ffffff',
    tabIndicator: '#e9e9ed',
    surface: '#ffffff',
    secondaryAction: '#ffffff',
    controlBorder: '#e4e7ed',
    inputBorder: '#e4e7ed',
    sheet: '#f5f7fa',
    tabBar: 'rgba(255,255,255,0.88)',
    scrim: 'rgba(0,0,0,0.44)',
    border: '#e4e7ed',
    hairline: 'rgba(24,24,27,0.08)',
    info: '#18181b',
    infoSoft: 'rgba(24,24,27,0.06)',
    success: '#247e4e',
    successSoft: '#eaf7f0',
    successBorder: '#b7e1c6',
    danger: '#c2413b',
    dangerSoft: '#fff0f0',
    dangerBorder: '#f1c1c1',
    badgeRed: '#dc2626',
    comment: '#b45309',
    commentSoft: '#fff3e6',
    commentBorder: '#f5cf9f',
    message: '#0f766e',
    messageSoft: '#e7f6f3',
    privateText: '#7c3aed',
    privateSoft: '#f3e8ff',
    privateBorder: '#d8b4fe',
  },
  dark: {
    isDark: true,
    text: '#f4f4f5',
    textSecondary: '#bcbcc0',
    textMuted: '#a6a6ac',
    textOnPrimary: '#ffffff',
    action: '#ededf0',
    actionText: '#18181b',
    toastBackground: '#303030',
    toastText: '#e5e5e5',
    toastBorder: '#454545',
    primarySoft: 'rgba(229,229,229,0.08)',
    background: '#181818',
    backgroundElement: '#303030',
    backgroundSelected: '#30343a',
    selectionBorder: '#67727e',
    selectionIndicator: '#abb9c8',
    selectionCheck: '#232323',
    tabIndicator: '#363636',
    surface: '#232323',
    secondaryAction: '#2a2a2a',
    controlBorder: '#767676',
    inputBorder: '#757575',
    sheet: '#2a2a2a',
    tabBar: 'rgba(35,35,35,0.94)',
    scrim: 'rgba(0,0,0,0.55)',
    border: '#3a3a3a',
    hairline: '#333333',
    info: '#d0d0d0',
    infoSoft: 'rgba(229,229,229,0.10)',
    success: '#9ed581',
    successSoft: 'rgba(158,213,129,0.12)',
    successBorder: 'rgba(158,213,129,0.26)',
    danger: '#ffaaa8',
    dangerSoft: '#492829',
    dangerBorder: '#aa6264',
    badgeRed: '#dc2626',
    comment: '#e6b568',
    commentSoft: 'rgba(230,181,104,0.12)',
    commentBorder: 'rgba(230,181,104,0.26)',
    message: '#8acdc2',
    messageSoft: 'rgba(138,205,194,0.12)',
    privateText: '#c9aff0',
    privateSoft: 'rgba(201,175,240,0.12)',
    privateBorder: 'rgba(201,175,240,0.26)',
  },
} as const;

export type ThemePalette = (typeof Colors)[keyof typeof Colors];
export type ThemeColor = Exclude<keyof ThemePalette, 'isDark'>;

export const Fonts = Platform.select({
  ios: {
    mono: 'ui-monospace',
  },
  default: {
    mono: 'monospace',
  },
  web: {
    mono: 'var(--font-mono)',
  },
});

export const Radii = {
  sheet: 26,
  card: 18,
  control: 12,
  inner: 10,
  tag: 7,
  pill: 999,
} as const;

/** 轻柔卡片投影，浅色克制留白、深色维持层次分离。 */
export function cardShadow(isDark: boolean): ViewStyle {
  return Platform.select<ViewStyle>({
    android: { elevation: isDark ? 0 : 1 },
    default: {
      shadowColor: '#18181b',
      shadowOpacity: isDark ? 0.28 : 0.04,
      shadowRadius: isDark ? 10 : 8,
      shadowOffset: { width: 0, height: 2 },
    },
  }) ?? {};
}

export const MaxContentWidth = 680;
