import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.travelaieditor.studio',
  appName: '旅剪大腦',
  webDir: 'dist',
  server: {
    // Use http scheme + cleartext so Android APK can connect directly to PC over Tailscale/LAN (http://100.x.x.x:8765)
    androidScheme: 'http',
    cleartext: true,
  },
  android: {
    allowMixedContent: true,
    backgroundColor: '#090b10',
  },
};

export default config;
