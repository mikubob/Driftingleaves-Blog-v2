import { StyleSheet, View } from 'react-native';

import type { ReviewNode } from '@/api/review';
import { AdminBadge } from '@/components/admin-badge';

/**
 * 讨论作者标识
 * 按评论或留言返回的身份信息显示作者标签。
 */
export function ReviewAuthorBadges({ node }: { node: ReviewNode }) {
  if (!node.articleAuthor && !node.siteAuthor && !node.siteAdmin) return null;

  return (
    <View style={styles.badges}>
      {node.articleAuthor && <AdminBadge label="本文作者" tone="pink" />}
      {node.siteAuthor && <AdminBadge label="本站作者" tone="teal" />}
      {node.siteAdmin && <AdminBadge label="站点管理员" tone="blue" />}
    </View>
  );
}

const styles = StyleSheet.create({
  badges: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 6,
  },
});
