package rw.lexora.portal;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentService.FileContent;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.documents.FileValidator;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.portal.PortalDtos.Attachment;
import rw.lexora.portal.PortalDtos.Message;

/**
 * Files on secure messages. Only the person who wrote a message can attach to it, a file gets the same type, size and
 * virus checks as any upload, and a download is only possible through a message the caller may already see.
 */
@Service
@Transactional
public class MessageAttachmentService {
    static final int MAX_PER_MESSAGE = 5;

    private final JdbcTemplate jdbc;
    private final DocumentStorage storage;
    private final FileValidator validator;
    private final AuditService audit;

    public MessageAttachmentService(JdbcTemplate jdbc, DocumentStorage storage, FileValidator validator, AuditService audit) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.validator = validator;
        this.audit = audit;
    }

    /** Fills in the attachment list of each message (one query for the whole list). */
    @Transactional(readOnly = true)
    public List<Message> enrich(List<Message> messages) {
        if (messages.isEmpty()) return messages;
        Map<UUID, List<Attachment>> by = jdbc.query("""
                select message_id, id, filename, size_bytes from message_attachments where message_id = any (?::uuid[]) order by created_at
                """, (rs, i) -> Map.entry(rs.getObject(1, UUID.class), new Attachment(rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4))),
                (Object) messages.stream().map(m -> m.id().toString()).toArray(String[]::new))
                .stream().collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        return messages.stream().map(m -> m.withAttachments(by.getOrDefault(m.id(), List.of()))).toList();
    }

    /** Attaches a file to a message the current user wrote in this client's thread. */
    public Attachment attach(UUID clientId, UUID messageId, String senderKind, MultipartFile file) {
        UUID sender = jdbc.query("select sender_user_id from messages where id = ? and client_id = ? and sender_kind = ?",
                (rs, i) -> rs.getObject(1, UUID.class), messageId, clientId, senderKind).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Message"));
        if (!sender.equals(CurrentUser.require().id())) throw ApiException.notFound("Message");
        Integer have = jdbc.queryForObject("select count(*) from message_attachments where message_id = ?", Integer.class, messageId);
        if (have != null && have >= MAX_PER_MESSAGE) {
            throw ApiException.badRequest("TOO_MANY_ATTACHMENTS", "A message can have at most " + MAX_PER_MESSAGE + " files");
        }
        var v = validator.validate(file);
        String key = UUID.randomUUID().toString();
        try {
            storage.store(key, v.bytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file could not be stored");
        }
        UUID id = jdbc.queryForObject("""
                insert into message_attachments (message_id, filename, content_type, size_bytes, sha256, storage_key)
                values (?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, messageId, v.filename(), v.contentType(), v.bytes().length, sha256(v.bytes()), key);
        audit.record("MESSAGE_ATTACHMENT_ADDED", "CLIENT", clientId.toString(), Map.of("messageId", messageId.toString(), "sizeBytes", v.bytes().length));
        return new Attachment(id, v.filename(), v.bytes().length);
    }

    /** Opens an attachment of a message in this client's thread; the caller has already been checked to see the message. */
    @Transactional(readOnly = true)
    public FileContent open(UUID clientId, UUID attachmentId, java.util.function.Predicate<UUID> mayReadMatter) {
        var row = jdbc.query("""
                select a.storage_key, a.filename, a.content_type, a.size_bytes, m.matter_id
                from message_attachments a join messages m on m.id = a.message_id
                where a.id = ? and m.client_id = ?
                """, (rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getObject(5, UUID.class)},
                attachmentId, clientId).stream().findFirst().orElseThrow(() -> ApiException.notFound("Attachment"));
        UUID matter = (UUID) row[4];
        if (matter != null && !mayReadMatter.test(matter)) throw ApiException.notFound("Attachment");
        try {
            return new FileContent((String) row[1], (String) row[2], (long) row[3], storage.open((String) row[0]));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file could not be read");
        }
    }

    /** Storage keys of a message's files, so the caller can remove them once the message is deleted. */
    @Transactional(readOnly = true)
    public List<String> keysOf(UUID messageId) {
        return jdbc.query("select storage_key from message_attachments where message_id = ?", (rs, i) -> rs.getString(1), messageId);
    }

    public void removeFiles(List<String> keys) {
        for (String k : keys) {
            try { storage.delete(k); } catch (IOException | RuntimeException e) { /* the row is gone; a leftover file is a clean-up matter */ }
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
