import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.newway.businessmanager',
  appName: 'New Way Business Manager',
  webDir: 'www',
  server: {
    url: 'https://inventory-ai-manager.hatchable.site',
    cleartext: false
  }
};

export default config;