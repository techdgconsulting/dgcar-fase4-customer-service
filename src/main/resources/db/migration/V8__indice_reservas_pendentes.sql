CREATE INDEX customer_reservas_pendentes_cursor_idx
    ON customer_reservas_abertura_os (requisicao_id) WHERE estado = 'PENDENTE';
