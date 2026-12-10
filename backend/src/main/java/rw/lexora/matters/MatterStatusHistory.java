package rw.lexora.matters;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "matter_status_history")
public class MatterStatusHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID matterId;
    @Enumerated(EnumType.STRING)
    private MatterStatus fromStatus;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatterStatus toStatus;
    private String reason;
    private UUID changedBy;
    @Column(nullable = false, updatable = false)
    private Instant changedAt;

    @PrePersist
    void onCreate() { changedAt = Instant.now(); }
}