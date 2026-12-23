import { useRef, useState, type ComponentProps, type ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated from 'react-native-reanimated';

import { BottomSheet } from '@/components/bottom-sheet';
import { ThemedText } from '@/components/themed-text';
import { ToolbarButton, type ToolbarAction } from '@/components/toolbar-button';
import { MaxContentWidth } from '@/constants/theme';
import { useTheme } from '@/hooks/use-theme';

const NAVIGATION_HEIGHT = 52;

type HeaderPrimaryAction = Pick<ToolbarAction, 'onPress' | 'disabled'> & {
  label: '新建' | '上传';
};

export type AdminHeaderActionsProps = {
  primary?: HeaderPrimaryAction | false;
  secondary?: readonly (ToolbarAction | false)[];
  /** 传入退出回调时，顶栏只显示当前模式的操作。 */
  onFinishSelection?: (() => void) | false;
  selectionBusy?: boolean;
};

/**
 * 管理页导航栏
 * 保持标题和操作区单行排列，用底部分割线区分页面内容。
 */
export function AdminNavigationBar({
  leading,
  title,
  trailing,
  separatorStyle,
  children,
}: {
  leading?: ReactNode;
  title?: string;
  trailing?: ReactNode;
  separatorStyle?: ComponentProps<typeof Animated.View>['style'];
  children?: ReactNode;
}) {
  const colors = useTheme();

  return (
    <View style={{ backgroundColor: colors.background }}>
      <View style={styles.bar}>
        {leading}
        <View style={styles.titleSlot}>
          {children ?? (
            <ThemedText
              accessibilityRole="header"
              type="heading"
              numberOfLines={1}
              maxFontSizeMultiplier={2}
              style={styles.title}>
              {title}
            </ThemedText>
          )}
        </View>
        {trailing ?? (leading ? <View style={styles.backSpacer} /> : null)}
      </View>
      <Animated.View
        pointerEvents="none"
        style={[styles.separator, { backgroundColor: colors.hairline }, separatorStyle]}
      />
    </View>
  );
}

/** 显示统一规格的导航返回按钮。 */
export function HeaderBackButton({ onPress }: { onPress: () => void }) {
  return <ToolbarButton variant="header" icon="back" label="返回" onPress={onPress} />;
}

/** 保留主操作，按可用次要操作数显示单个入口或更多菜单。 */
export function AdminHeaderActions({
  primary, secondary = [], onFinishSelection, selectionBusy,
}: AdminHeaderActionsProps) {
  if (onFinishSelection) {
    return (
      <ToolbarButton
        variant="header"
        icon="done"
        label="完成多选"
        text="完成"
        disabled={selectionBusy}
        onPress={onFinishSelection}
      />
    );
  }

  const actions = secondary.filter((action): action is ToolbarAction => action !== false);
  if (!primary && actions.length === 0) return null;

  return (
    <View style={styles.actions}>
      {primary && <ToolbarButton variant="primary" icon="add" text={primary.label} {...primary} />}
      {actions.length === 1 && <ToolbarButton variant="header" {...actions[0]} />}
      {actions.length > 1 && <HeaderOverflowMenu actions={actions} />}
    </View>
  );
}

/** 显示更多操作，选择菜单项后先收起抽屉。 */
function HeaderOverflowMenu({ actions }: { actions: ToolbarAction[] }) {
  const [open, setOpen] = useState(false);
  const pendingAction = useRef<(() => void) | null>(null);

  return (
    <>
      <ToolbarButton
        variant="header"
        icon="more"
        label="更多操作"
        active={actions.some(({ active, count }) => active || (count ?? 0) > 0)}
        onPress={() => setOpen(true)}
      />
      {open && (
        <BottomSheet
          title="更多操作"
          compact
          close={() => {
            const onPress = pendingAction.current;
            pendingAction.current = null;
            setOpen(false);
            onPress?.();
          }}>
          {(dismiss) =>
            actions.map((action) => (
              <ToolbarButton
                key={action.icon}
                {...action}
                variant="menu"
                onPress={() => {
                  // 等更多操作抽屉收起后再执行选中的操作。
                  if (pendingAction.current) return;
                  pendingAction.current = action.onPress;
                  dismiss();
                }}
              />
            ))
          }
        </BottomSheet>
      )}
    </>
  );
}

const styles = StyleSheet.create({
  bar: {
    height: NAVIGATION_HEIGHT,
    width: '100%',
    maxWidth: MaxContentWidth,
    alignSelf: 'center',
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 16,
    gap: 8,
  },
  titleSlot: {
    flex: 1,
    minWidth: 0,
    alignSelf: 'stretch',
    justifyContent: 'center',
  },
  title: {
    textAlign: 'center',
  },
  backSpacer: {
    width: 40,
  },
  actions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  separator: {
    position: 'absolute',
    bottom: 0,
    left: 0,
    right: 0,
    height: StyleSheet.hairlineWidth,
  },
});
