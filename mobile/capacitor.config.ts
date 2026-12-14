import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'rw.lexora.staff',
  appName: 'Lexora',
  webDir: 'dist/mobile/browser',
  // The app talks only to the firm's own server. No remote web content is loaded into the app.
  server: { androidScheme: 'https' },
};

export default config;
