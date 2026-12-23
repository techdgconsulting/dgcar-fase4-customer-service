ALTER TABLE customer_clientes ADD COLUMN exclusao_em_curso BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE customer_veiculos ADD COLUMN exclusao_em_curso BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE customer_reservas_abertura_os (
    requisicao_id UUID PRIMARY KEY,
    cliente_id BIGINT NOT NULL REFERENCES customer_clientes(id),
    veiculo_id BIGINT NOT NULL REFERENCES customer_veiculos(id),
    estado VARCHAR(12) NOT NULL CHECK (estado IN ('PENDENTE','CONFIRMADA','CANCELADA')),
    os_id UUID,
    criada_em TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizada_em TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((estado = 'CONFIRMADA') = (os_id IS NOT NULL))
);
CREATE INDEX customer_reservas_abertura_cliente_idx ON customer_reservas_abertura_os(cliente_id,estado);
CREATE INDEX customer_reservas_abertura_veiculo_idx ON customer_reservas_abertura_os(veiculo_id,estado);
CREATE UNIQUE INDEX customer_reservas_abertura_os_unica_idx ON customer_reservas_abertura_os(os_id) WHERE os_id IS NOT NULL;
