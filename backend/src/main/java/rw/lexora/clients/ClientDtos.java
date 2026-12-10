package rw.lexora.clients;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ClientDtos {
    private ClientDtos() {}

    public record ContactRequest(@NotBlank @Size(max = 150) String fullName, @Size(max = 100) String position,
                                 @Email @Size(max = 254) String email,
                                 @Pattern(regexp = "^[+0-9 ()\\-]{7,30}$", message = "Phone number is not valid") String phone,
                                 boolean primary) {}

    public record ContactDto(UUID id, String fullName, String position, String email, String phone, boolean primary) {
        static ContactDto from(ClientContact c) {
            return new ContactDto(c.getId(), c.getFullName(), c.getPosition(), c.getEmail(), c.getPhone(), c.isPrimary());
        }
    }

    public record ClientRequest(@NotNull ClientType type,
                                @Size(max = 100) String firstName, @Size(max = 100) String lastName,
                                @Size(max = 40) String nationalId, @Past LocalDate dateOfBirth,
                                @Size(max = 200) String companyName, @Size(max = 40) String registrationNumber,
                                @Email @Size(max = 254) String email,
                                @Pattern(regexp = "^[+0-9 ()\\-]{7,30}$", message = "Phone number is not valid") String phone,
                                @Size(max = 255) String address, @Size(max = 100) String city,
                                @Size(max = 100) String country, ClientStatus status,
                                @Valid List<ContactRequest> contacts) {}

    public record ClientSummary(UUID id, String reference, ClientType type, ClientStatus status, String displayName,
                                String email, String phone, String city, Instant createdAt) {
        static ClientSummary from(Client c) {
            return new ClientSummary(c.getId(), c.getReference(), c.getType(), c.getStatus(), c.getDisplayName(),
                    c.getEmail(), c.getPhone(), c.getCity(), c.getCreatedAt());
        }
    }

    public record MatterRef(UUID id, String reference, String title, String status) {}

    public record ClientDetail(UUID id, String reference, ClientType type, ClientStatus status, String displayName,
                               String firstName, String lastName, String nationalId, LocalDate dateOfBirth,
                               String companyName, String registrationNumber, String email, String phone,
                               String address, String city, String country, Instant createdAt, Instant updatedAt,
                               List<ContactDto> contacts, List<MatterRef> matters) {
        static ClientDetail from(Client c, List<MatterRef> matters) {
            return new ClientDetail(c.getId(), c.getReference(), c.getType(), c.getStatus(), c.getDisplayName(),
                    c.getFirstName(), c.getLastName(), c.getNationalId(), c.getDateOfBirth(), c.getCompanyName(),
                    c.getRegistrationNumber(), c.getEmail(), c.getPhone(), c.getAddress(), c.getCity(), c.getCountry(),
                    c.getCreatedAt(), c.getUpdatedAt(), c.getContacts().stream().map(ContactDto::from).toList(), matters);
        }
    }

    public record DuplicateCheckRequest(@Size(max = 200) String name, @Size(max = 40) String nationalId,
                                        @Size(max = 40) String registrationNumber, @Size(max = 254) String email,
                                        @Size(max = 30) String phone, UUID excludeId) {}

    public record DuplicateCandidate(UUID id, String reference, String displayName, String status, List<String> reasons) {}

    public record HistoryEntry(String action, String actorEmail, Instant occurredAt, Object details) {}
}