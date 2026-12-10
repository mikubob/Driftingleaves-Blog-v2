import { StyleSheet, View } from 'react-native';

import type { ReviewNode } from '@/api/review';
import { AdminBadge } from '@/components/admin-badge';

/** 显示评论或留言接口返回的作者身份。 */
export function ReviewAuthorBadges({ node }: { node: ReviewNode }) {
  if (!node.articleAuthor && !node.siteAuthor && !node.siteAdmin) return null;

  return (
    <View style={styles.badges}>
      {node.articleAuthor && <AdminBadge label="本文作者" tone="author" />}
      {node.siteAuthor && <AdminBadge label="本站作者" tone="siteAuthor" />}
      {node.siteAdmin && <AdminBadge label="站点管理员" tone="private" />}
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
