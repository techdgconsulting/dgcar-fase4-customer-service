-- Registros anteriores permanecem sem dados não conhecidos.
ALTER TABLE customer_veiculos ADD COLUMN marca VARCHAR(50);
ALTER TABLE customer_veiculos ADD COLUMN modelo VARCHAR(100);
ALTER TABLE customer_veiculos ADD COLUMN ano INTEGER;
-- A migração falha sem alterar dados se placas existentes colidirem após normalização.
CREATE UNIQUE INDEX customer_veiculo_placa_normalizada ON customer_veiculos (replace(upper(placa), '-', ''));
