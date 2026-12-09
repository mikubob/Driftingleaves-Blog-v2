import { Platform, type ViewStyle } from 'react-native';

/** 浅色与深色主题色板，与 Web 管理端及移动端规范保持一致。 */
export const Colors = {
  light: {
    text: '#18181b',
    textSecondary: '#52525b',
    textMuted: '#858892',
    textOnPrimary: '#ffffff',
    action: '#2455d6',
    actionText: '#ffffff',
    selectionBorder: '#2455d6',
    selectionSurface: '#f4f7ff',
    toastBackground: '#1e232d',
    toastText: '#f8fafc',
    toastBorder: 'rgba(255,255,255,0.08)',
    primarySoft: 'rgba(24,24,27,0.07)',
    background: '#f5f7fa',
    backgroundElement: '#eff1f5',
    backgroundSelected: '#e4e7ed',
    surface: '#ffffff',
    input: '#f2f4f7',
    sheet: '#f5f7fa',
    glass: 'rgba(245,247,250,0.86)',
    tabBar: 'rgba(255,255,255,0.88)',
    scrim: 'rgba(0,0,0,0.44)',
    border: '#e4e7ed',
    hairline: 'rgba(24,24,27,0.08)',
    info: '#2563eb',
    infoSoft: '#edf3ff',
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
    text: '#e4e7ee',
    textSecondary: '#9aa2b1',
    textMuted: '#6d7584',
    textOnPrimary: '#f8fafc',
    action: '#3b6de0',
    actionText: '#f8fafc',
    selectionBorder: '#4f80e8',
    selectionSurface: '#1c2333',
    toastBackground: '#262c38',
    toastText: '#eef1f6',
    toastBorder: 'rgba(226,232,240,0.14)',
    primarySoft: 'rgba(226,232,240,0.08)',
    background: '#111318',
    backgroundElement: '#222732',
    backgroundSelected: '#2a303d',
    surface: '#191d24',
    input: '#1f242e',
    sheet: '#151920',
    glass: 'rgba(17,19,24,0.88)',
    tabBar: 'rgba(23,27,34,0.92)',
    scrim: 'rgba(0,0,0,0.58)',
    border: '#2b313e',
    hairline: 'rgba(226,232,240,0.09)',
    info: '#6ea3f8',
    infoSoft: 'rgba(59,109,224,0.16)',
    success: '#4cc38a',
    successSoft: 'rgba(76,195,138,0.14)',
    successBorder: 'rgba(76,195,138,0.26)',
    danger: '#e87373',
    dangerSoft: 'rgba(232,115,115,0.14)',
    dangerBorder: 'rgba(232,115,115,0.26)',
    badgeRed: '#dc2626',
    comment: '#e5ae4d',
    commentSoft: 'rgba(229,174,77,0.14)',
    commentBorder: 'rgba(229,174,77,0.26)',
    message: '#3ec2b3',
    messageSoft: 'rgba(62,194,179,0.14)',
    privateText: '#b794f4',
    privateSoft: 'rgba(183,148,244,0.14)',
    privateBorder: 'rgba(183,148,244,0.26)',
  },
} as const;

export type ThemePalette = (typeof Colors)[keyof typeof Colors];
export type ThemeColor = keyof typeof Colors.light & keyof typeof Colors.dark;

export const Fonts = Platform.select({
  ios: {
    sans: 'system-ui',
    serif: 'Georgia',
    rounded: 'ui-rounded',
    mono: 'ui-monospace',
  },
  default: {
    sans: 'sans-serif',
    serif: 'serif',
    rounded: 'sans-serif',
    mono: 'monospace',
  },
  web: {
    sans: 'var(--font-display)',
    serif: 'Georgia, serif',
    rounded: 'var(--font-rounded)',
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

export const Spacing = {
  half: 2,
  one: 4,
  two: 8,
  three: 16,
  four: 24,
  five: 32,
  six: 64,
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

export const BottomTabInset = Platform.select({ ios: 50, android: 80 }) ?? 0;
export const MaxContentWidth = 680;
