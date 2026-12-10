-- Soft-deleted clients/contacts must not block re-using their e-mail address.
-- Replace the table-wide UNIQUE constraints with unique indexes over live rows only.

ALTER TABLE clients DROP CONSTRAINT IF EXISTS uq_clients_email;
CREATE UNIQUE INDEX uq_clients_email_active ON clients (LOWER(email)) WHERE is_deleted = FALSE;

ALTER TABLE client_contacts DROP CONSTRAINT IF EXISTS uq_client_contacts_email;
CREATE UNIQUE INDEX uq_client_contacts_email_active ON client_contacts (LOWER(email)) WHERE is_deleted = FALSE;
