import type { CapacitorConfig } from '@capacitor/cli'

const config: CapacitorConfig = {
  appId: 'com.easyaccounts.mobile',
  appName: '钱途',
  webDir: 'dist',
  bundledWebRuntime: false,
  server: {
    ...(process.env.CAP_SERVER_URL ? { url: process.env.CAP_SERVER_URL, cleartext: true } : {}),
  },
  android: { allowMixedContent: process.env.EA_COURSE_LAN === '1' },
}

export default config
