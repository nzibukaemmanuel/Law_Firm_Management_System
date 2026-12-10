package rw.lexora.matters;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Timeline entry. Privileged entries (strategy, legal notes) need the LEGAL_NOTES_READ permission. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "matter_events")
public class MatterEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID matterId;
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false)
    private EventType type;
    @Column(nullable = false)
    private String title;
    private String body;
    @Column(nullable = false)
    private LocalDate eventDate = LocalDate.now();
    @Column(nullable = false)
    private boolean privileged = true;
    private UUID createdBy;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() { createdAt = Instant.now(); }
}