-- Dados anteriores permanecem sem documento até sua conciliação com a origem.
ALTER TABLE customer_clientes ADD COLUMN documento VARCHAR(14);
ALTER TABLE customer_clientes ADD COLUMN telefone VARCHAR(20);
ALTER TABLE customer_clientes ADD COLUMN cep VARCHAR(9);
CREATE UNIQUE INDEX customer_documento_unico ON customer_clientes (documento) WHERE documento IS NOT NULL;
