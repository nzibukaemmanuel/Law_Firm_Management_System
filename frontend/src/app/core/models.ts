export interface UserSummary {
  id: string;
  email: string;
  fullName: string;
  roles: string[];
  permissions: string[];
  mfaEnabled: boolean;
  mfaRequired?: boolean;
  /** True when the user must set up MFA before anything else works. */
  mfaSetupRequired?: boolean;
}
export interface AuthResponse { accessToken: string; expiresIn: number; user: UserSummary; }
export interface PageResponse<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number; }
export interface UserDto {
  id: string; email: string; fullName: string; phone?: string; status: 'PENDING' | 'ACTIVE' | 'LOCKED' | 'DISABLED';
  mfaEnabled: boolean; roles: string[]; lastLoginAt?: string; lockedUntil?: string; createdAt: string;
}
export interface RoleDto { id: string; code: string; name: string; description?: string; systemRole: boolean; permissions: string[]; }
export interface PermissionDto { code: string; module: string; description?: string; }
export interface MfaSetup { secret: string; otpauthUri: string; }
export interface MfaEnabled { recoveryCodes: string[]; }