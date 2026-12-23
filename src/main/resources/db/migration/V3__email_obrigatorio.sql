-- Cadastros anteriores devem receber e-mail válido antes desta migração.
ALTER TABLE customer_clientes ALTER COLUMN email SET NOT NULL;
ALTER TABLE customer_clientes ADD CONSTRAINT customer_email_formato CHECK (
    length(trim(email)) > 0 AND email = trim(email)
    AND email ~ '^[^@[:space:]]+@[^@[:space:]]+$'
);
