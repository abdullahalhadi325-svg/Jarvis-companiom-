import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.hadi.jarvis',
  appName: 'Jarvis',
  webDir: 'dist',
  backgroundColor: '#fafaf9',
  android: {
    allowMixedContent: false,
  },
};

export default config;
