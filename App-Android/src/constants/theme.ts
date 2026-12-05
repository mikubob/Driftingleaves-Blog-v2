import { Platform, type ViewStyle } from 'react-native';

/** 浅色与深色主题色板，与 Web 管理端及移动端规范保持一致。 */
export const Colors = {
  light: {
    text: '#18181b',
    textSecondary: '#52525b',
    textMuted: '#858892',
    textOnPrimary: '#ffffff',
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
    success: '#258552',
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
    text: '#f4f4f5',
    textSecondary: '#a1a1aa',
    textMuted: '#71717a',
    textOnPrimary: '#111113',
    primarySoft: 'rgba(255,255,255,0.09)',
    background: '#0a0a0c',
    backgroundElement: '#232327',
    backgroundSelected: '#2c2c31',
    surface: '#18181b',
    input: '#222226',
    sheet: '#141417',
    glass: 'rgba(16,16,19,0.86)',
    tabBar: 'rgba(22,22,26,0.88)',
    scrim: 'rgba(0,0,0,0.62)',
    border: '#2c2c31',
    hairline: 'rgba(255,255,255,0.09)',
    info: '#60a5fa',
    infoSoft: 'rgba(59,130,246,0.16)',
    success: '#4ade80',
    successSoft: 'rgba(34,197,94,0.16)',
    successBorder: 'rgba(74,222,128,0.28)',
    danger: '#f87171',
    dangerSoft: 'rgba(239,68,68,0.16)',
    dangerBorder: 'rgba(248,113,113,0.30)',
    badgeRed: '#dc2626',
    comment: '#fbbf24',
    commentSoft: 'rgba(245,158,11,0.16)',
    commentBorder: 'rgba(251,191,36,0.30)',
    message: '#2dd4bf',
    messageSoft: 'rgba(20,184,166,0.16)',
    privateText: '#c084fc',
    privateSoft: 'rgba(168,85,247,0.16)',
    privateBorder: 'rgba(192,132,252,0.28)',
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
