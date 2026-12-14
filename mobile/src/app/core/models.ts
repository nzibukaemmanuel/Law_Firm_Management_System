export interface ApiEnvelope<T> {
  success: boolean;
  data?: T;
  error?: { code: string; message: string };
}

export interface UserSummary {
  id: string;
  email: string;
  fullName: string;
  roles: string[];
  permissions: string[];
  mfaEnabled: boolean;
  mfaRequired?: boolean;
  mfaSetupRequired?: boolean;
}

export interface AuthResponse {
  accessToken: string;
  expiresIn: number;
  user: UserSummary;
  /** Present only because this app asks for it with the X-Lexora-Client header. */
  refreshToken?: string;
}

export interface PageResponse<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number; }

export interface CalendarEvent {
  id: string; eventType: string; title: string; description?: string; matterId?: string; matterReference?: string;
  startsAt: string; endsAt?: string; location?: string; court?: string; status: string;
  attendees: { id: string; name: string }[];
}

export interface TaskItem {
  id: string; title: string; description?: string; matterId?: string; matterReference?: string; priority: string;
  status: 'OPEN' | 'IN_PROGRESS' | 'DONE' | 'CANCELLED'; dueDate?: string; overdue: boolean; canChangeStatus: boolean;
}

export interface MatterSummary {
  id: string; reference: string; title: string; status: string; priority: string; clientName: string; leadLawyer?: string;
  court?: string; openedOn: string;
}

export interface MatterDetail extends MatterSummary {
  description?: string; category?: { name: string }; clientReference?: string; jurisdiction?: string; caseNumber?: string;
  parties: { id: string; type: string; name: string }[]; lawyers: { name: string; role: string }[];
  access: { canWrite: boolean };
}

export interface TimeEntry {
  id: string; matterId: string; matterReference: string; workDate: string; hours: number; hourlyRate: number;
  amount: number; billable: boolean; description: string; invoiceId?: string;
}

export interface NotificationItem { id: string; kind: string; title: string; link?: string; read: boolean; createdAt: string; }
export interface Inbox { unread: number; items: NotificationItem[]; }

export const pretty = (s: string | undefined): string => (s ?? '').replace(/_/g, ' ').toLowerCase().replace(/^./, (c) => c.toUpperCase());
export const rwf = (n: number): string => `RWF ${Math.round(n).toLocaleString('en-US')}`;
