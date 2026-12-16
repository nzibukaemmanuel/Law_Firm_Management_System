package rw.lexora.firm;

/** The firm's details as they appear on invoices and statements. Everything except the name may be empty. */
public record FirmProfile(String name, String address, String phone, String email, String vatNumber) {
    /** Lines under the firm name on a printed document; empty ones are left out. */
    public java.util.List<String> lines() {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!address.isBlank()) for (String l : address.split("\\r?\\n")) if (!l.isBlank()) out.add(l.trim());
        String contact = String.join("   ", java.util.stream.Stream.of(phone, email).filter(s -> !s.isBlank()).toList());
        if (!contact.isBlank()) out.add(contact);
        if (!vatNumber.isBlank()) out.add("VAT / TIN: " + vatNumber);
        return out;
    }
}
