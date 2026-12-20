ALTER TABLE customer_accounts ADD COLUMN phone VARCHAR(15);
ALTER TABLE customer_accounts ADD COLUMN password_hash VARCHAR(100);
ALTER TABLE customer_accounts ADD COLUMN shipping_address VARCHAR(500);
ALTER TABLE customer_accounts ADD COLUMN city VARCHAR(80);
ALTER TABLE customer_accounts ADD COLUMN state VARCHAR(80);
ALTER TABLE customer_accounts ADD COLUMN pincode VARCHAR(6);
ALTER TABLE customer_accounts ADD COLUMN landmark VARCHAR(160);
-- Pending registrations contain only a password hash, never a plaintext password.
ALTER TABLE customer_email_challenges ADD COLUMN registration_json TEXT;
