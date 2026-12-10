package rw.lexora.clients;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A named contact person of a corporate client. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "client_contacts")
public class ClientContact {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String fullName;
    private String position;
    private String email;
    private String phone;
    @Column(name = "is_primary", nullable = false)
    private boolean primary;
}