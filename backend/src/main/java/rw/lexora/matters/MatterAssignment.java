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
@Table(name = "matter_assignments")
public class MatterAssignment {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID matterId;
    @Column(nullable = false, updatable = false)
    private UUID userId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AssignmentRole role;
    private UUID assignedBy;
    @Column(nullable = false, updatable = false)
    private Instant assignedAt;

    @PrePersist
    void onCreate() { assignedAt = Instant.now(); }
}