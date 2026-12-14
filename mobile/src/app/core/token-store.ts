import { SecureStorage } from '@aparajita/capacitor-secure-storage';
import { Capacitor } from '@capacitor/core';

const KEY = 'lexora_refresh_token';

/**
 * Where the long-lived refresh token is kept. On a phone it goes to the operating system's secure store (Keychain on
 * iOS, Keystore-backed storage on Android). In a browser (development preview) it is held in memory only: never in
 * localStorage, where any script could read it.
 */
export abstract class TokenStore {
  abstract get(): Promise<string | null>;
  abstract set(token: string): Promise<void>;
  abstract clear(): Promise<void>;
}

export class MemoryTokenStore extends TokenStore {
  private value: string | null = null;
  async get(): Promise<string | null> { return this.value; }
  async set(token: string): Promise<void> { this.value = token; }
  async clear(): Promise<void> { this.value = null; }
}

export class SecureTokenStore extends TokenStore {
  async get(): Promise<string | null> {
    const v = await SecureStorage.get(KEY, false, false);
    return typeof v === 'string' ? v : null;
  }
  async set(token: string): Promise<void> { await SecureStorage.set(KEY, token, false, false); }
  async clear(): Promise<void> { await SecureStorage.remove(KEY, false); }
}

/** The right store for where the app is running. Registered in app.config.ts. */
export const createTokenStore = (): TokenStore => (Capacitor.isNativePlatform() ? new SecureTokenStore() : new MemoryTokenStore());
