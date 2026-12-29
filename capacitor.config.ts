import type { CapacitorConfig } from '@capacitor/cli'

/**
 * VOLTA sur Android et iOS : les écrans du site, embarqués par Capacitor.
 *
 * « npm run build:mobile » construit avec .env.mobile (adresse complète du
 * serveur), puis copie le résultat dans android/ et ios/. Voir docs/mobile.md.
 */
const config: CapacitorConfig = {
  appId: 'com.voltaci.app',
  appName: 'VOLTA',
  webDir: 'dist',
  // Origines https://localhost (Android) et capacitor://localhost (iOS),
  // autorisées par le CORS du serveur (SecurityConfig).
  server: { androidScheme: 'https', iosScheme: 'capacitor', hostname: 'localhost' },
  android: { allowMixedContent: false },
  ios: { contentInset: 'automatic' },
  plugins: {
    SplashScreen: { launchAutoHide: true, launchShowDuration: 3000, backgroundColor: '#0b1f3a', showSpinner: false },
  },
}

export default config
