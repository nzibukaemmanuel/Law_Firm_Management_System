import { environment } from '../../environments/environment';

/** Base address of the firm's Lexora server, fixed when the app is built. */
export const API_BASE = environment.apiBase.replace(/\/+$/, '');
