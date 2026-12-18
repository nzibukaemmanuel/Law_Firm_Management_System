/** Types mirroring the Phase 3 backend DTOs. */
export interface Count { key: string; label: string; value: number; }
export interface Dashboard {
  firmWide: boolean;
  matters?: { total: number; open: number; openedLast30Days: number; byStatus: Count[]; byCategory: Count[] };
  clients?: { total: number; active: number; newThisMonth: number; byStatus: Count[] };
  workload?: { userId: string; name: string; leadMatters: number; supportingMatters: number; openTasks?: number; overdueTasks?: number; upcomingDeadlines?: number }[];
  conflictsAwaitingReview?: number;
  recentActivity: { type: string; title: string; reference: string; matterId: string; at: string }[];
  myTasks?: { open: number; overdue: number; dueThisWeek: number };
  upcoming?: { id: string; eventType: string; title: string; matterReference?: string; startsAt: string }[];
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

export const EVENT_TYPES = ['APPOINTMENT', 'HEARING', 'DEADLINE', 'MEETING'];
export interface CalendarEvent {
  id: string; eventType: string; title: string; description?: string; matterId?: string; matterReference?: string;
  startsAt: string; endsAt?: string; location?: string; court?: string; status: 'SCHEDULED' | 'COMPLETED' | 'CANCELLED';
  rescheduleCount: number; statusReason?: string; attendees: { id: string; name: string }[]; canEdit: boolean;
}
export interface TaskItem {
  id: string; title: string; description?: string; matterId?: string; matterReference?: string; assigneeId: string; assigneeName: string;
  priority: 'LOW' | 'NORMAL' | 'HIGH' | 'URGENT'; status: 'OPEN' | 'IN_PROGRESS' | 'DONE' | 'CANCELLED'; dueDate?: string; overdue: boolean;
  createdByName: string; canEdit: boolean; canChangeStatus: boolean;
}
export interface TaskComment { id: string; authorName: string; body: string; createdAt: string; }
export interface TaskDetail { task: TaskItem; comments: TaskComment[]; }
export interface NotificationItem { id: string; kind: string; title: string; link?: string; read: boolean; createdAt: string; }
export interface Inbox { unread: number; items: NotificationItem[]; }

/** Value for a datetime-local input from an ISO instant (local time). */
export function toLocalInput(iso: string): string {
  const d = new Date(iso);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}
/** ISO instant from a datetime-local value, or null when empty. */
export function fromLocalInput(v: string | null | undefined): string | null {
  return v ? new Date(v).toISOString() : null;
}

export const PAYMENT_METHODS = ['CASH', 'BANK_TRANSFER', 'MOBILE_MONEY', 'CARD', 'CHEQUE'];
export interface InvoiceSummary {
  id: string; invoiceNumber?: string; matterId?: string | null; matterReference?: string | null; clientName: string;
  status: 'DRAFT' | 'ISSUED' | 'PARTIALLY_PAID' | 'PAID' | 'CREDITED' | 'VOID'; total: number; paidAmount: number; balance: number;
  issuedOn?: string; dueDate?: string; overdue: boolean; clientId?: string;
}
export interface InvoiceItem { lineNo: number; description: string; quantity: number; unitAmount: number; amount: number; }
export interface PaymentItem { id: string; amount: number; withheldAmount?: number; whtCertificate?: string; method: string; reference?: string; paidOn: string; recordedBy: string; reversed?: boolean; reversalReason?: string | null; reversedAt?: string | null; receiptNumber?: string; excessToTrust?: number; splitCount?: number; proofs?: PaymentProof[]; }
export interface PaymentProof { id: string; filename: string; sizeBytes: number; uploadedBy: string; uploadedAt: string; }
export interface CreditNoteItem { id: string; creditNumber: string; amount: number; reason: string; createdBy: string; createdAt: string; }
export interface RefundItem { id: string; amount: number; method: string; reference?: string; refundedOn: string; reason: string; recordedBy: string; }
/** A sensitive billing action either ran (invoice) or now waits for a second person (approval). */
export interface ActionOutcome { invoice?: InvoiceDetail; approval?: { id: string; summary: string } }
export interface InvoiceDetail {
  summary: InvoiceSummary; taxRate: number; subtotal: number; taxAmount: number; notes?: string; voidReason?: string;
  items: InvoiceItem[]; payments: PaymentItem[]; canIssue: boolean; canVoid: boolean; canRecordPayment: boolean;
  creditedAmount?: number; withheldAmount?: number; refundedAmount?: number; refundableAmount?: number;
  creditNotes?: CreditNoteItem[]; refunds?: RefundItem[]; canCredit?: boolean; canRefund?: boolean;
  /** The first lines are billed time and expenses and stay fixed; the rest are manual. */
  entryLineCount?: number;
  /** A payment the client says they made, waiting for the firm to confirm. Only people who confirm payments receive it. */
  waitingClaim?: WaitingClaim | null;
}
export interface WaitingClaim { id: string; amount: number; method: string; reference?: string | null; paidOn: string; reportedAt: string; }
export interface TimeEntryItem { id: string; matterId: string; matterReference: string; userName: string; workDate: string; hours: number; hourlyRate: number; amount: number; billable: boolean; description: string; invoiceId?: string; }
export interface ExpenseItem { id: string; matterId?: string; matterReference?: string; incurredOn: string; amount: number; description: string; billable: boolean; invoiceId?: string; }
/** One possible match from the quick conflict look-up. */
export interface QuickConflictMatch { entityType: string; matchedName: string; clientReference?: string; matterReference?: string; score: number; }

export interface BillingSummary { outstanding: number; overdue: number; collectedThisMonth: number; draftCount: number; issuedCount: number; withheldThisMonth: number; creditedThisMonth: number; }

/** Whole Rwandan francs, e.g. "RWF 118,000". */
export function rwf(n: number | null | undefined): string {
  return 'RWF ' + new Intl.NumberFormat('en-US').format(n ?? 0);
}

export interface PortalUserItem { userId: string; email: string; fullName: string; status: string; }
export interface MessageAttachment { id: string; filename: string; sizeBytes: number; }
export interface MessageItem { attachments?: MessageAttachment[]; id: string; matterId?: string; matterReference?: string; senderKind: 'STAFF' | 'CLIENT'; senderName: string; body: string; createdAt: string; read: boolean; readAt?: string | null; }
export interface CommunicationItem { id: string; matterReference?: string; channel: string; direction: string; summary: string; occurredAt: string; loggedBy: string; }
export interface PortalMe { clientName: string; clientReference: string; fullName: string; }
export interface PortalMatter { id: string; reference: string; title: string; status: string; category?: string; openedOn: string; leadLawyer?: string; nextStep?: string | null; nextStepOn?: string | null; nextHearing?: { id: string; startsAt: string; court: string | null } | null; }
export interface PortalDocument { id: string; title: string; category?: string; matterReference?: string; versionNo: number; updatedAt: string; }
export interface PortalInvoice { id: string; invoiceNumber: string; matterReference: string; status: string; total: number; paidAmount: number; balance: number; issuedOn: string; dueDate?: string; lines: { description: string; amount: number }[]; taxAmount?: number; creditedAmount?: number; withheldAmount?: number; refundedAmount?: number; payments?: { id?: string; paidOn: string; amount: number; method: string; receiptNumber?: string }[]; }
export interface UploadItem { id: string; clientId: string; clientName: string; matterId?: string; matterReference?: string; filename: string; sizeBytes: number; note?: string; status: 'PENDING' | 'ACCEPTED' | 'REJECTED'; reviewNote?: string; documentId?: string; createdAt: string; }
export interface AppointmentItem { id: string; clientId: string; clientName: string; matterId?: string; matterReference?: string; preferredStart: string; durationMinutes: number; topic: string; note?: string; status: 'PENDING' | 'CONFIRMED' | 'DECLINED'; responseNote?: string; eventId?: string; createdAt: string; }
export const CHANNELS = ['CALL', 'MEETING', 'EMAIL', 'LETTER', 'SMS', 'OTHER'];

export interface ReportPoint { label: string; a: number; b: number; }
export interface ReportSection { heading: string; columns: string[]; rows: ReportPoint[]; }
export interface ReportData { title: string; sections: ReportSection[]; }
export interface ConsentEntry { id: string; purpose: string; granted: boolean; method: string; notes?: string; recordedBy: string; recordedAt: string; }
export interface ConsentView { current: { purpose: string; granted?: boolean; since?: string }[]; history: ConsentEntry[]; }
export interface DataRequestItem { id: string; clientId: string; clientName: string; requestType: string; details: string; status: 'OPEN' | 'FULFILLED' | 'REJECTED'; dueDate: string; overdue: boolean; decisionNotes?: string; createdAt: string; }
export const CONSENT_PURPOSES = ['SERVICE_DELIVERY', 'MARKETING', 'THIRD_PARTY_SHARING', 'CROSS_BORDER_TRANSFER', 'PORTAL_COMMUNICATION'];
export const CONSENT_METHODS = ['WRITTEN', 'VERBAL', 'ELECTRONIC', 'ENGAGEMENT_LETTER'];
export const REQUEST_TYPES = ['ACCESS', 'CORRECTION', 'ERASURE', 'OBJECTION', 'PORTABILITY'];

/** Client trust money: a record of what the firm holds for each client, never a movement of money. */
export interface TrustAccount { clientId: string; clientName: string; balance: number; lastEntry?: string }
export interface TrustEntry {
  id: string; clientId: string; clientName: string; matterId?: string; kind: 'DEPOSIT' | 'WITHDRAWAL' | 'INVOICE_TRANSFER' | 'REVERSAL';
  signedAmount: number; method?: string; reference?: string; description: string; entryDate: string; invoiceId?: string;
  invoiceNumber?: string; reversesId?: string; reversed: boolean; recordedBy: string; createdAt: string; canReverse: boolean;
}
export interface TrustReconciliation { id: string; periodEnd: string; bankBalance: number; ledgerTotal: number; difference: number; notes?: string; recordedBy: string }
export interface TrustSummary { totalHeld: number; clientsWithFunds: number; lastReconciliation?: TrustReconciliation }
/** A trust action either was recorded (entry) or now waits for a second person (approval). */
export interface TrustResult { entry?: TrustEntry; approval?: { id: string; summary: string } }

/** Retention review: documents past their retention date. Nothing is ever deleted automatically. */
export interface RetentionItem {
  id: string; title: string; matterReference?: string; clientName?: string; category?: string; policy?: string; retentionUntil?: string;
  daysOverdue: number; legalHold: boolean; legalHoldReason?: string; confidentiality: string; versions: number; totalBytes: number; disposalPending: boolean;
}
export interface RetentionSummary { pastRetention: number; comingUp: number; onHold: number; disposed: number }
export interface RetentionDisposal {
  id: string; title: string; matterReference?: string; clientName?: string; category?: string; versions: number; retentionUntil: string;
  reason: string; requestedBy: string; approvedBy?: string; disposedAt: string;
}

export interface ReportSchedule {
  id: string; name: string; kind: 'operations' | 'finance' | 'staff'; format: 'xlsx' | 'pdf' | 'csv'; frequency: 'WEEKLY' | 'MONTHLY';
  dayOfWeek: number | null; dayOfMonth: number | null; active: boolean; nextRunAt: string; lastRunAt: string | null; lastError: string | null;
  createdBy: string; canManage: boolean;
}
export interface GeneratedReport { id: string; scheduleId: string; scheduleName: string; kind: string; format: string; filename: string; sizeBytes: number; generatedAt: string; }
