import type { ReactNode } from 'react';

import { BottomSheet } from '@/components/bottom-sheet';

/** 文章模块抽屉封装：复用统一不透明苹果底部抽屉，支持半屏/全屏停靠与紧凑确认。 */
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
