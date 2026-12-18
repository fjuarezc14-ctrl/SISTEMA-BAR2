-- Script de reversión controlada de la migración V2 (QA-012 y QA-013)
-- Usar únicamente ante rollback de versión acompañado de respaldo pg_dump previo.
BEGIN;

DROP INDEX IF EXISTS idx_reservations_date_status;
DROP INDEX IF EXISTS idx_table_sessions_mesa_status;
DROP INDEX IF EXISTS idx_qr_order_payments_status;
DROP INDEX IF EXISTS idx_pagos_turno_caja;
DROP INDEX IF EXISTS idx_pagos_venta_id;
DROP INDEX IF EXISTS idx_detalle_ventas_venta_id;
DROP INDEX IF EXISTS idx_ventas_turno_caja;
DROP INDEX IF EXISTS idx_ventas_estado_fecha;
DROP INDEX IF EXISTS idx_pedidos_table_session;
DROP INDEX IF EXISTS idx_pedidos_mesa_estado;
DROP INDEX IF EXISTS idx_detalle_pedidos_pedido_id;
DROP INDEX IF EXISTS idx_detalle_pedidos_kds;
DROP INDEX IF EXISTS uk_mesas_qr_token;

ALTER TABLE receta_insumos DROP CONSTRAINT IF EXISTS chk_receta_insumos_cantidad_positive;
ALTER TABLE productos DROP CONSTRAINT IF EXISTS chk_productos_precio_non_negative;
ALTER TABLE productos DROP CONSTRAINT IF EXISTS chk_productos_stock_non_negative;

DELETE FROM flyway_schema_history WHERE version = '2';

COMMIT;
