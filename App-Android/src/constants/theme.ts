import { Platform, type ViewStyle } from 'react-native';

/** 浅色与深色主题色板，与 Web 管理端及移动端规范保持一致。 */
export const Colors = {
  light: {
    isDark: false,
    text: '#18181b',
    textSecondary: '#52525b',
    textMuted: '#71717a',
    textOnPrimary: '#ffffff',
    action: '#18181b',
    actionText: '#ffffff',
    toastBackground: '#1e232d',
    toastText: '#f8fafc',
    toastBorder: 'rgba(255,255,255,0.08)',
    primarySoft: 'rgba(24,24,27,0.07)',
    background: '#f5f7fa',
    backgroundElement: '#f2f4f7',
    backgroundSelected: '#e6e8ee',
    surface: '#ffffff',
    secondaryAction: '#ffffff',
    input: '#f2f4f7',
    sheet: '#f5f7fa',
    glass: 'rgba(245,247,250,0.86)',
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
    text: '#e4e7ee',
    textSecondary: '#9aa2b1',
    textMuted: '#8b93a3',
    textOnPrimary: '#f8fafc',
    action: '#f4f4f5',
    actionText: '#111318',
    toastBackground: '#262c38',
    toastText: '#eef1f6',
    toastBorder: 'rgba(226,232,240,0.14)',
    primarySoft: 'rgba(226,232,240,0.08)',
    background: '#111318',
    backgroundElement: '#1f232c',
    backgroundSelected: '#2a303d',
    surface: '#191d24',
    secondaryAction: '#222732',
    input: '#1f242e',
    sheet: '#151920',
    glass: 'rgba(17,19,24,0.88)',
    tabBar: 'rgba(23,27,34,0.92)',
    scrim: 'rgba(0,0,0,0.58)',
    border: '#2b313e',
    hairline: 'rgba(226,232,240,0.09)',
    info: '#f4f4f5',
    infoSoft: 'rgba(244,244,245,0.10)',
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
export type ThemeColor = Exclude<keyof ThemePalette, 'isDark'>;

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
