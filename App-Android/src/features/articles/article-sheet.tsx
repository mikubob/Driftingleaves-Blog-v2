import type { ReactNode } from 'react';

import { BottomSheet } from '@/components/bottom-sheet';

/**
 * 文章操作抽屉
 * 编辑表单可在半屏与全屏之间切换，确认操作使用紧凑布局。
 */
export function ArticleSheet({
  title,
  close,
  compact = false,
  hideCloseButton = false,
  dismissDisabled = false,
  children,
}: {
  title: string;
  close: () => void;
  compact?: boolean;
  hideCloseButton?: boolean;
  dismissDisabled?: boolean;
  children: ReactNode;
}) {
  return (
    <BottomSheet title={title} close={close} compact={compact} hideCloseButton={hideCloseButton} dismissDisabled={dismissDisabled}>
      {children}
    </BottomSheet>
  );
}
