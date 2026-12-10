# ER Diagram (conceptual)
```mermaid
erDiagram
  USER ||--o{ USER_ROLE : has
  ROLE ||--o{ USER_ROLE : grants
  ROLE ||--o{ ROLE_PERMISSION : has
  PERMISSION ||--o{ ROLE_PERMISSION : in
  USER ||--o{ REFRESH_TOKEN : owns
  USER ||--o| STAFF : "is"
  DEPARTMENT ||--o{ STAFF : contains
  CLIENT ||--o{ CLIENT_CONTACT : has
  CLIENT ||--o{ CLIENT_USER : "portal login"
  USER ||--o{ CLIENT_USER : links
  CLIENT ||--o{ MATTER : instructs
  MATTER ||--o{ MATTER_PARTY : involves
  MATTER ||--o{ MATTER_ASSIGNMENT : staffed_by
  STAFF ||--o{ MATTER_ASSIGNMENT : works_on
  MATTER ||--o{ MATTER_STATUS_HISTORY : tracks
  MATTER ||--o{ DOCUMENT : holds
  DOCUMENT ||--o{ DOCUMENT_VERSION : versions
  DOCUMENT ||--o{ DOCUMENT_PERMISSION : shared_via
  MATTER ||--o{ HEARING : schedules
  MATTER ||--o{ DEADLINE : has
  MATTER ||--o{ TASK : has
  TASK ||--o{ TASK_COMMENT : has
  MATTER ||--o{ INVOICE : billed_by
  INVOICE ||--o{ INVOICE_ITEM : lists
  INVOICE ||--o{ PAYMENT : settled_by
  MATTER ||--o{ EXPENSE : incurs
  MATTER ||--o{ TIME_ENTRY : records
  USER ||--o{ AUDIT_LOG : acts
```
Phase 1 creates only identity/audit tables; the rest arrive with their modules.