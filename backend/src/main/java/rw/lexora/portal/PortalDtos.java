package rw.lexora.portal;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class PortalDtos {
    private PortalDtos() {}

    public record InviteRequest(@NotBlank @Email @Size(max = 200) String email, @NotBlank @Size(max = 200) String fullName) {}

    public record PortalUser(UUID userId, String email, String fullName, String status) {}

    public record DeleteMessageRequest(@NotBlank @Size(max = 500) String reason) {}
    public record MessageRequest(@NotBlank @Size(max = 4000) String body, UUID matterId) {}

    public record Attachment(UUID id, String filename, long sizeBytes) {}

    public record Message(UUID id, UUID matterId, String matterReference, String senderKind, String senderName, String body,
                          Instant createdAt, boolean read, Instant readAt, java.util.List<Attachment> attachments) {
        public Message(UUID id, UUID matterId, String matterReference, String senderKind, String senderName, String body,
                       Instant createdAt, boolean read) {
            this(id, matterId, matterReference, senderKind, senderName, body, createdAt, read, null, java.util.List.of());
        }

        /** With the moment the other side read it (null while unread). */
        public Message(UUID id, UUID matterId, String matterReference, String senderKind, String senderName, String body,
                       Instant createdAt, Instant readAt) {
            this(id, matterId, matterReference, senderKind, senderName, body, createdAt, readAt != null, readAt, java.util.List.of());
        }

        public Message withAttachments(java.util.List<Attachment> files) {
            return new Message(id, matterId, matterReference, senderKind, senderName, body, createdAt, read, readAt, files);
        }
    }

    public record CommunicationRequest(@NotBlank String channel, @NotBlank String direction,
                                       @NotBlank @Size(max = 2000) String summary, UUID matterId, Instant occurredAt) {}

    public record Communication(UUID id, UUID matterId, String matterReference, String channel, String direction,
                                String summary, Instant occurredAt, String loggedBy) {}

    // ---- what a client sees ----
    public record Me(String clientName, String clientReference, String fullName) {}

    /** The next hearing is only its date and court; its title and notes are internal and never shown. */
    public record NextHearing(UUID id, Instant startsAt, String court) {}

    public record PortalMatter(UUID id, String reference, String title, String status, String category, LocalDate openedOn,
                               String leadLawyer, String nextStep, LocalDate nextStepOn, NextHearing nextHearing) {}

    public record PortalDocument(UUID id, String title, String category, String matterReference, int versionNo,
                                 Instant updatedAt) {}

    public record PortalInvoice(UUID id, String invoiceNumber, String matterReference, String status, long total,
                                long paidAmount, long balance, LocalDate issuedOn, LocalDate dueDate, List<Line> lines,
                                List<PortalPayment> payments, long taxAmount, long creditedAmount, long withheldAmount,
                                long refundedAmount) {}

    /** A payment the firm recorded on an invoice, newest first. */
    public record PortalPayment(UUID id, LocalDate paidOn, long amount, String method, String receiptNumber) {}

    public record LastPayment(long amount, LocalDate paidOn, String invoiceNumber) {}

    public record Line(String description, long amount) {}

    /** Money the firm holds for the client. The wording of each line is fixed by the system, never the staff's own notes. */
    public record FundsEntry(LocalDate date, String label, long amount, long balanceAfter, String reference) {}

    public record Funds(long balance, List<FundsEntry> entries) {}

    /** The client's home screen: what needs their attention, in numbers. Nothing here is detail of a case. */
    public record NextAppointment(String topic, Instant startsAt, int durationMinutes, String location, UUID eventId) {}

    public record Home(NextAppointment nextAppointment, int unreadMessages, int unpaidInvoices, int overdueInvoices,
                       long balanceDue, int newDocuments, int pendingUploads, int pendingAppointments, int activeMatters,
                       long paidTotal, LastPayment lastPayment, int waitingPayments, long waitingPaymentAmount) {}
}
