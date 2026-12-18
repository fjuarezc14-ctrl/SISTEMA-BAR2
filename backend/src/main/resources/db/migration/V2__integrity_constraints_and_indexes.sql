-- Migración V2: Restricciones defensivas de integridad e índices justificados por consultas reales.
-- Compatible con datos existentes (usa NOT VALID + VALIDATE CONSTRAINT y verifica duplicados previos).

-- 1. Restricciones de integridad en inventario, precios y recetas (QA-012)
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_productos_stock_non_negative') THEN
        ALTER TABLE productos
            ADD CONSTRAINT chk_productos_stock_non_negative CHECK (stock_actual >= 0) NOT VALID;
    END IF;
    ALTER TABLE productos VALIDATE CONSTRAINT chk_productos_stock_non_negative;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_productos_precio_non_negative') THEN
        ALTER TABLE productos
            ADD CONSTRAINT chk_productos_precio_non_negative CHECK (precio_venta >= 0) NOT VALID;
    END IF;
    ALTER TABLE productos VALIDATE CONSTRAINT chk_productos_precio_non_negative;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_receta_insumos_cantidad_positive') THEN
        ALTER TABLE receta_insumos
            ADD CONSTRAINT chk_receta_insumos_cantidad_positive CHECK (cantidad > 0) NOT VALID;
    END IF;
    ALTER TABLE receta_insumos VALIDATE CONSTRAINT chk_receta_insumos_cantidad_positive;
END $$;

-- Índice único parcial sobre qr_token de mesas (evita colisión de QRs sin romper filas sin token)
CREATE UNIQUE INDEX IF NOT EXISTS uk_mesas_qr_token
    ON mesas (qr_token) WHERE qr_token IS NOT NULL;

-- 2. Índices justificados por consultas reales y EXPLAIN ANALYZE (QA-013)
-- KDS Barra y Servicio (polling frecuente sobre ítems activos)
CREATE INDEX IF NOT EXISTS idx_detalle_pedidos_kds
    ON detalle_pedidos (estado_preparacion, fecha_hora_envio)
    WHERE estado_preparacion IN ('PENDIENTE', 'EN_PREPARACION', 'LISTO', 'RECOGIDO');

CREATE INDEX IF NOT EXISTS idx_detalle_pedidos_pedido_id
    ON detalle_pedidos (pedido_id);

-- Pedidos por mesa y sesión QR
CREATE INDEX IF NOT EXISTS idx_pedidos_mesa_estado
    ON pedidos (mesa_id, estado);

CREATE INDEX IF NOT EXISTS idx_pedidos_table_session
    ON pedidos (table_session_id)
    WHERE table_session_id IS NOT NULL;

-- Ventas, detalles y pagos (reportes, consolidado y cierre de turno)
CREATE INDEX IF NOT EXISTS idx_ventas_estado_fecha
    ON ventas (estado, fecha_hora_emision);

CREATE INDEX IF NOT EXISTS idx_ventas_turno_caja
    ON ventas (turno_caja_id);

CREATE INDEX IF NOT EXISTS idx_detalle_ventas_venta_id
    ON detalle_ventas (venta_id);

CREATE INDEX IF NOT EXISTS idx_pagos_venta_id
    ON pagos (venta_id);

CREATE INDEX IF NOT EXISTS idx_pagos_turno_caja
    ON pagos (turno_caja_id);

-- Pagos QR pendientes de verificación/cobro (polling QrOrdersPanel)
CREATE INDEX IF NOT EXISTS idx_qr_order_payments_status
    ON qr_order_payments (status, created_at)
    WHERE status IN ('PENDING_DIGITAL_VERIFY', 'PENDING_WAITER_CASH', 'COLLECTED_BY_WAITER');

-- Sesiones de mesa activas
CREATE INDEX IF NOT EXISTS idx_table_sessions_mesa_status
    ON table_sessions (mesa_id, status)
    WHERE status IN ('WAITING_WAITER', 'ACTIVE');

-- Reservas por fecha y estado (solapes y disponibilidad diaria)
CREATE INDEX IF NOT EXISTS idx_reservations_date_status
    ON reservations (reservation_date_time, status);
