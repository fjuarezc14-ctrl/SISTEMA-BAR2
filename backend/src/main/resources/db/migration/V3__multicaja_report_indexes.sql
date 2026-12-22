-- Migración V3: Índices adicionales para reportes Multicaja, turnos y bitácora.

CREATE INDEX IF NOT EXISTS idx_ventas_cash_register_fecha
    ON ventas (cash_register_id, fecha_hora_emision)
    WHERE estado = 'EMITIDA';

CREATE INDEX IF NOT EXISTS idx_turnos_caja_estado_register
    ON turnos_caja (estado, cash_register_id);

CREATE INDEX IF NOT EXISTS idx_turnos_caja_fecha_apertura
    ON turnos_caja (fecha_apertura DESC);

CREATE INDEX IF NOT EXISTS idx_cash_audit_events_created
    ON cash_audit_events (created_at DESC);
