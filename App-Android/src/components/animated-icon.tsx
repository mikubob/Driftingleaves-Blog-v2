import { Image } from 'expo-image';
import * as SplashScreen from 'expo-splash-screen';
import { useEffect, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, { Easing, Keyframe } from 'react-native-reanimated';
import { scheduleOnRN } from 'react-native-worklets';

import appJson from '../../app.json';

const DURATION = 360;

/** 网站漂流叶启动遮罩：与系统冷启动背景（#242424）和漂流叶图标无缝衔接后淡出。 */
export function AnimatedSplashOverlay({
  visible,
  onVisibilityChange,
}: {
  visible: boolean;
  onVisibilityChange: (visible: boolean) => void;
}) {
  const [animate, setAnimate] = useState(false);

  useEffect(() => {
    if (!animate || !visible) return;
    const fallback = setTimeout(() => onVisibilityChange(false), DURATION + 180);
    return () => clearTimeout(fallback);
  }, [animate, onVisibilityChange, visible]);

  if (!visible) return null;

  const splashKeyframe = new Keyframe({
    0: {
      transform: [{ scale: 1 }],
      opacity: 1,
    },
    35: {
      transform: [{ scale: 1.03 }],
      opacity: 1,
      easing: Easing.out(Easing.cubic),
    },
    100: {
      opacity: 0,
      transform: [{ scale: 0.96 }],
      easing: Easing.in(Easing.cubic),
    },
  });

  const content = (
    <Image
      source={require('../../assets/images/splash-icon.png')}
      style={styles.icon}
      contentFit="contain"
    />
  );

  return animate ? (
    <Animated.View
      pointerEvents="none"
      entering={splashKeyframe.duration(DURATION).withCallback((finished) => {
        'worklet';
        if (finished) {
          scheduleOnRN(onVisibilityChange, false);
        }
      })}
      style={styles.splashOverlay}>
      {content}
    </Animated.View>
  ) : (
    <View
      pointerEvents="none"
      onLayout={() => {
        SplashScreen.hideAsync().finally(() => {
          setAnimate(true);
        });
      }}
      style={styles.splashOverlay}>
      {content}
    </View>
  );
}

const styles = StyleSheet.create({
  splashOverlay: {
    ...StyleSheet.absoluteFill,
    backgroundColor: appJson.expo.extra.splashBackgroundColor,
    alignItems: 'center',
    justifyContent: 'center',
    zIndex: 1000,
  },
  icon: {
    width: 96,
    height: 96,
  },
});
