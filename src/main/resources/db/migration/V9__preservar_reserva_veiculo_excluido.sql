ALTER TABLE customer_reservas_abertura_os ADD COLUMN veiculo_id_original BIGINT;
UPDATE customer_reservas_abertura_os SET veiculo_id_original=veiculo_id;
ALTER TABLE customer_reservas_abertura_os ALTER COLUMN veiculo_id_original SET NOT NULL;
ALTER TABLE customer_reservas_abertura_os DROP CONSTRAINT customer_reservas_abertura_os_veiculo_id_fkey;
ALTER TABLE customer_reservas_abertura_os ALTER COLUMN veiculo_id DROP NOT NULL;
ALTER TABLE customer_reservas_abertura_os
    ADD CONSTRAINT customer_reservas_veiculo_fkey FOREIGN KEY (veiculo_id) REFERENCES customer_veiculos(id) ON DELETE SET NULL,
    ADD CONSTRAINT customer_reservas_veiculo_cancelada_check CHECK (veiculo_id IS NOT NULL OR estado='CANCELADA'),
    ADD CONSTRAINT customer_reservas_veiculo_original_check CHECK (veiculo_id IS NULL OR veiculo_id=veiculo_id_original);
