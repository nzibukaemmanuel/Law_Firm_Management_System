# Lexora staff app

Ionic 9 + Capacitor 8 + Angular 22 app for firm staff: calendar, tasks, matters (read-only), time entry, notifications.

## Run in a browser
    npm ci
    npm start            # uses src/environments/environment.ts

## Test and build
    npx ng test --watch=false
    npx ng build

## Native builds
1. Set `apiBase` in `src/environments/environment.prod.ts` to the firm's HTTPS API.
2. `npm run build`, then `npx cap add android` (or `ios`) and `npx cap sync`.
3. Open in Android Studio / Xcode.
The server must list `https://localhost` (Android) and `capacitor://localhost` (iOS) in `CORS_ALLOWED_ORIGINS`.

## Security
The refresh token is returned in the body only because the app sends `X-Lexora-Client: mobile`, and is stored in the Keychain/Keystore. See `docs/AUTHENTICATION_AND_SECURITY.md`.

## Not done yet
Device testing, offline mode, push notifications, in-app MFA enrolment, store release.
