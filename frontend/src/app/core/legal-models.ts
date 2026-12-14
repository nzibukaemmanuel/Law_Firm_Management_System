/** Types mirroring the Phase 3 backend DTOs. */
export interface Count { key: string; label: string; value: number; }
export interface Dashboard {
  firmWide: boolean;
  matters?: { total: number; open: number; openedLast30Days: number; byStatus: Count[]; byCategory: Count[] };
  clients?: { total: number; active: number; newThisMonth: number; byStatus: Count[] };
  workload?: { userId: string; name: string; leadMatters: number; supportingMatters: number }[];
  conflictsAwaitingReview?: number;
  recentActivity: { type: string; title: string; reference: string; matterId: string; at: string }[];
}

export interface ClientSummary { id: string; reference: string; type: 'INDIVIDUAL' | 'CORPORATE'; status: string; displayName: string; email?: string; phone?: string; city?: string; createdAt: string; }
export interface ClientContact { id?: string; fullName: string; position?: string; email?: string; phone?: string; primary: boolean; }
export interface MatterRef { id: string; reference: string; title: string; status: string; }
export interface ClientDetail extends ClientSummary {
  firstName?: string; lastName?: string; nationalId?: string; dateOfBirth?: string; companyName?: string; registrationNumber?: string;
  address?: string; country?: string; updatedAt: string; contacts: ClientContact[]; matters: MatterRef[];
}
export interface DuplicateCandidate { id: string; reference: string; displayName: string; status: string; reasons: string[]; }
export interface HistoryEntry { action: string; actorEmail?: string; occurredAt: string; details?: string; }
export interface ImportRow { row: number; outcome: string; displayName?: string; reference?: string; message: string; }
export interface ImportReport { dryRun: boolean; total: number; imported: number; duplicates: number; errors: number; rows: ImportRow[]; }

export interface Category { id: string; code: string; name: string; }
export interface Department { id: string; code: string; name: string; }
export interface LawyerOption { id: string; fullName: string; email: string; canLead: boolean; }
export interface LawyerRef { userId: string; fullName: string; role: 'LEAD' | 'SUPPORTING'; }
export interface Party { id: string; type: string; name: string; description?: string; email?: string; phone?: string; }
export interface MatterSummary { id: string; reference: string; title: string; status: string; priority: string; category?: Category; clientId: string; clientName?: string; clientReference?: string; leadLawyer?: string; court?: string; openedOn: string; updatedAt: string; }
export interface MatterDetail {
  id: string; reference: string; title: string; description?: string; status: string; priority: string; category?: Category;
  clientId: string; clientName?: string; clientReference?: string; department?: Department; court?: string; jurisdiction?: string; caseNumber?: string;
  openedOn: string; closedOn?: string; closureReason?: string; parties: Party[]; lawyers: LawyerRef[];
  conflictCheck?: { id: string; reference: string; decision?: string };
  access: { canWrite: boolean; canAssign: boolean; canViewPrivileged: boolean }; createdAt: string; updatedAt: string;
}
export interface TimelineEntry { kind: string; id: string; at: string; date?: string; type: string; title: string; body?: string; privileged: boolean; actor?: string; }

export interface ConflictSubject { id?: string; name: string; role: string; identifier?: string; }
export interface ConflictMatch { id: string; subjectName: string; entityType: string; matchedName: string; matchedField: string; clientReference?: string; matterReference?: string; score: number; }
export interface ConflictSummary { id: string; reference: string; purpose?: string; status: string; decision?: string; requestedBy: string; matchCount: number; createdAt: string; }
export interface ConflictDetail { id: string; reference: string; purpose?: string; status: string; decision?: string; requestedBy: string; reviewedBy?: string; reviewedAt?: string; reviewNotes?: string; subjects: ConflictSubject[]; matches: ConflictMatch[]; createdAt: string; }

export interface DocVersion { versionNo: number; filename: string; contentType: string; sizeBytes: number; sha256: string; comment?: string; uploadedBy: string; uploadedAt: string; }
export interface DocSummary { id: string; title: string; matterId?: string; matterReference?: string; clientId?: string; category?: string; confidentiality: string; status: string; currentVersionNo: number; filename: string; contentType: string; sizeBytes: number; sharedWithClient: boolean; uploadedBy: string; updatedAt: string; }
export interface DocDetail {
  id: string; title: string; description?: string; matterId?: string; matterReference?: string; clientId?: string; category?: Category;
  confidentiality: string; status: string; currentVersionNo: number; sharedWithClient: boolean; createdBy: string; createdAt: string; updatedAt: string;
  versions: DocVersion[]; grantedUserIds: string[]; access: { canWrite: boolean; canManagePermissions: boolean; canShare: boolean };
}

export const pretty = (s: string | undefined | null): string => (s ?? '').replace(/_/g, ' ').toLowerCase().replace(/^\w/, (c) => c.toUpperCase());
export const fileSize = (n: number): string => (n < 1024 ? `${n} B` : n < 1048576 ? `${(n / 1024).toFixed(1)} KB` : `${(n / 1048576).toFixed(1)} MB`);
export const MATTER_STATUSES = ['NEW', 'UNDER_REVIEW', 'ACTIVE', 'PENDING', 'ON_HOLD', 'CLOSED', 'ARCHIVED'];
export const STATUS_BADGE: Record<string, string> = {
  ACTIVE: 'lx-badge-ok', NEW: 'lx-badge-neutral', UNDER_REVIEW: 'lx-badge-neutral', PENDING: 'lx-badge-neutral', ON_HOLD: 'lx-badge-neutral',
  CLOSED: 'lx-badge-neutral', ARCHIVED: 'lx-badge-neutral', PROSPECT: 'lx-badge-neutral', INACTIVE: 'lx-badge-neutral',
};
