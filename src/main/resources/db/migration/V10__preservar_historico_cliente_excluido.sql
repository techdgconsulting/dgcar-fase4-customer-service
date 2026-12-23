-- Mantém identificadores e eventos de clientes excluídos sem apagar histórico ou outbox.
ALTER TABLE customer_status_historico DROP CONSTRAINT customer_status_historico_cliente_id_fkey;
ALTER TABLE customer_outbox DROP CONSTRAINT customer_outbox_cliente_id_fkey;
ALTER TABLE customer_reservas_abertura_os DROP CONSTRAINT customer_reservas_abertura_os_cliente_id_fkey;
ALTER TABLE customer_reservas_abertura_os ADD COLUMN cliente_id_original BIGINT;
UPDATE customer_reservas_abertura_os SET cliente_id_original=cliente_id;
ALTER TABLE customer_reservas_abertura_os ALTER COLUMN cliente_id_original SET NOT NULL;
ALTER TABLE customer_reservas_abertura_os ALTER COLUMN cliente_id DROP NOT NULL;
ALTER TABLE customer_reservas_abertura_os ADD CONSTRAINT customer_reservas_cliente_fkey FOREIGN KEY (cliente_id) REFERENCES customer_clientes(id) ON DELETE SET NULL;
ALTER TABLE customer_reservas_abertura_os ADD CONSTRAINT customer_reservas_cliente_original_check CHECK (cliente_id IS NULL OR cliente_id=cliente_id_original);
ALTER TABLE customer_reservas_abertura_os ADD CONSTRAINT customer_reservas_cliente_cancelada_check CHECK (cliente_id IS NOT NULL OR estado='CANCELADA');
