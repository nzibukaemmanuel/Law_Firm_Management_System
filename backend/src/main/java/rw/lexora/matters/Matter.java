package rw.lexora.matters;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** References to other aggregates are plain UUIDs to keep module boundaries loose. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "matters")
public class Matter {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false)
    private String reference;
    @Column(nullable = false)
    private String title;
    private String description;
    @Column(nullable = false)
    private UUID categoryId;
    @Column(nullable = false, updatable = false)
    private UUID clientId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatterStatus status = MatterStatus.NEW;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatterPriority priority = MatterPriority.MEDIUM;
    private UUID departmentId;
    private String court;
    private String jurisdiction;
    private String caseNumber;
    @Column(nullable = false)
    private LocalDate openedOn = LocalDate.now();
    private LocalDate closedOn;
    private String closureReason;
    private UUID conflictCheckId;
    private String conflictOverrideReason;
    private UUID conflictOverrideBy;
    private UUID createdBy;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() { createdAt = Instant.now(); updatedAt = createdAt; }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }
}