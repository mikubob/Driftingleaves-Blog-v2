/**
 * 管理页标签配色
 * 每组依次保存浅色文字、浅色背景、深色文字和深色背景的颜色。
 */
export const badgeColors = {
  green: ['#166534', '#e9f8ed', '#a5e8b5', '#173527'],
  blue: ['#1e40af', '#e9f1ff', '#a9c7ff', '#203453'],
  red: ['#a51e2b', '#ffedef', '#ffafb7', '#461f28'],
  cyan: ['#155e75', '#e1f7fb', '#92e1f2', '#12363e'],
  amber: ['#854d0e', '#fff3d1', '#ffd486', '#403015'],
  teal: ['#115e59', '#dff7ef', '#8ce3d0', '#163a34'],
  burgundy: ['#87204e', '#fbe6ef', '#f7a5c7', '#431d32'],
  orange: ['#9a3412', '#ffeadb', '#ffb787', '#462919'],
  lime: ['#3f6212', '#edf8da', '#c1e792', '#293719'],
  violet: ['#5b21b6', '#f0e8ff', '#d1b4ff', '#362450'],
  pink: ['#9d174d', '#fce9f6', '#f5a8dc', '#44213c'],
  sky: ['#075985', '#e2f4ff', '#a1d8ff', '#1a3548'],
  indigo: ['#4338a0', '#ecebff', '#c3c1ff', '#2d2b56'],
  bronze: ['#784422', '#f5eade', '#edc1a0', '#3c2a23'],
  'strong-cyan': ['#ffffff', '#146478', '#0b2330', '#67c9e4'],
  'strong-amber': ['#ffffff', '#876009', '#2a1e0a', '#edbd58'],
  'strong-teal': ['#ffffff', '#0b6954', '#102d29', '#5bc8ae'],
  'strong-red': ['#ffffff', '#ba2938', '#320d17', '#f7838d'],
  'strong-burgundy': ['#ffffff', '#872655', '#330f23', '#e885b3'],
  'strong-orange': ['#ffffff', '#a74918', '#301d11', '#f5a267'],
  'strong-lime': ['#ffffff', '#526d14', '#242b12', '#b0cf59'],
} as const;

export type BadgeColor = keyof typeof badgeColors;
