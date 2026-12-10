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
@Table(name = "matter_parties")
public class MatterParty {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID matterId;
    @Enumerated(EnumType.STRING)
    @Column(name = "party_type", nullable = false)
    private PartyType type;
    @Column(nullable = false)
    private String name;
    private String description;
    private String email;
    private String phone;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() { createdAt = Instant.now(); }
}