ALTER TABLE customer_clientes ADD COLUMN email VARCHAR(100);
ALTER TABLE customer_clientes ADD CONSTRAINT customer_email_nao_vazio CHECK (email IS NULL OR length(trim(email)) > 0);
