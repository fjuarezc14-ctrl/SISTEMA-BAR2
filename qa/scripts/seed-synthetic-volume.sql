-- Dataset sintético realista para Fase 2 (ejecutar exclusivamente en jaranabar_qa_perf dentro de bar-database-qa)
BEGIN;
SET LOCAL synchronous_commit = off;

-- 1. Asegurar operador admin para referencias FK
DO $$
DECLARE
  v_admin_id integer;
  v_caja_id integer;
  v_prod_ids integer[];
  v_mesa_ids integer[];
BEGIN
  SELECT id INTO v_admin_id FROM usuarios WHERE username = 'admin' LIMIT 1;
  SELECT id INTO v_caja_id FROM cash_registers WHERE code = 'CAJA-01' LIMIT 1;
  SELECT array_agg(id ORDER BY id) INTO v_prod_ids FROM productos WHERE disponible = true;
  SELECT array_agg(id ORDER BY id) INTO v_mesa_ids FROM mesas;

  IF v_admin_id IS NULL OR v_caja_id IS NULL OR array_length(v_prod_ids, 1) IS NULL OR array_length(v_mesa_ids, 1) IS NULL THEN
    RAISE EXCEPTION 'Faltan datos base (admin, CAJA-01, productos o mesas) para poblar dataset sintético.';
  END IF;

  -- 2. 300 turnos de caja históricos cerrados
  INSERT INTO turnos_caja (usuario_id, cash_register_id, fecha_apertura, fecha_cierre, fondo_inicial,
    total_efectivo_sistema, total_yape_sistema, total_tarjeta_sistema, conteo_efectivo_ciego,
    diferencia, estado, version, waiter_cash_adjustment)
  SELECT v_admin_id, v_caja_id,
    now() - (g || ' days')::interval,
    now() - (g || ' days')::interval + interval '8 hours',
    200.00, 1500.00, 800.00, 400.00, 1700.00, 0.00, 'CERRADO', 0, 0.00
  FROM generate_series(1, 300) AS g;

  -- 3. 3,000 table_sessions (2,980 CLOSED, 20 ACTIVE)
  INSERT INTO table_sessions (mesa_id, status, opened_at, closed_at, session_token, version)
  SELECT v_mesa_ids[1 + (g % array_length(v_mesa_ids, 1))],
    CASE WHEN g > 2980 THEN 'ACTIVE' ELSE 'CLOSED' END,
    now() - ((g % 90) || ' days')::interval,
    CASE WHEN g > 2980 THEN NULL ELSE now() - ((g % 90) || ' days')::interval + interval '2 hours' END,
    'qa-sess-' || g || '-' || substr(md5(g::text), 1, 8),
    0
  FROM generate_series(1, 3000) AS g;

  -- 4. 10,000 pedidos (9,950 PAGADO, 50 PENDIENTE/EN_PREPARACION)
  INSERT INTO pedidos (mesa_id, usuario_id, table_session_id, order_source, fecha_hora_apertura,
    tipo_pedido, numero_comensales, estado, total_acumulado, reserved_credit, version)
  SELECT v_mesa_ids[1 + (g % array_length(v_mesa_ids, 1))],
    v_admin_id,
    (SELECT id FROM table_sessions ORDER BY id LIMIT 1 OFFSET (g % 3000)),
    CASE WHEN g % 3 = 0 THEN 'QR_TABLE' ELSE 'POS' END,
    now() - ((g % 90) || ' days')::interval - ((g % 300) || ' minutes')::interval,
    'MESA', 4,
    CASE WHEN g > 9950 THEN 'PENDIENTE' ELSE 'PAGADO' END,
    56.00, 0.00, 0
  FROM generate_series(1, 10000) AS g;

  -- 5. 25,000 detalle_pedidos (2.5 por pedido promedio)
  INSERT INTO detalle_pedidos (pedido_id, producto_id, cantidad, precio_unitario, subtotal,
    estado_preparacion, requires_preparation, fecha_hora_envio, version)
  SELECT p.id,
    v_prod_ids[1 + ((p.id + d) % array_length(v_prod_ids, 1))],
    1, 28.00, 28.00,
    CASE WHEN p.estado = 'PENDIENTE' AND d = 1 THEN 'PENDIENTE'
         WHEN p.estado = 'PENDIENTE' AND d = 2 THEN 'EN_PREPARACION'
         ELSE 'ENTREGADO' END,
    (d = 2), p.fecha_hora_apertura, 0
  FROM pedidos p
  CROSS JOIN LATERAL generate_series(1, CASE WHEN p.id % 2 = 0 THEN 3 ELSE 2 END) AS d;

  -- 6. 10,000 ventas y 25,000 detalle_ventas + 12,000 pagos
  WITH t_first AS (SELECT id FROM turnos_caja ORDER BY id LIMIT 1)
  INSERT INTO ventas (pedido_id, usuario_id, cash_register_id, turno_caja_id, serie_comprobante,
    numero_comprobante, tipo_comprobante, fecha_hora_emision, subtotal, igv, total_venta,
    reservation_credit, estado)
  SELECT p.id, v_admin_id, v_caja_id, (SELECT id FROM t_first),
    'B001', lpad(p.id::text, 8, '0'), 'BOLETA', p.fecha_hora_apertura + interval '45 minutes',
    47.46, 8.54, 56.00, 0.00, 'EMITIDA'
  FROM pedidos p;

  INSERT INTO detalle_ventas (venta_id, producto_id, cantidad, precio_unitario, costo_unitario, subtotal)
  SELECT v.id, v_prod_ids[1 + ((v.id + d) % array_length(v_prod_ids, 1))],
    1, 28.00, 8.00, 28.00
  FROM ventas v
  CROSS JOIN LATERAL generate_series(1, CASE WHEN v.id % 2 = 0 THEN 3 ELSE 2 END) AS d;

  INSERT INTO pagos (venta_id, turno_caja_id, metodo_pago, monto_pagado, monto_recibido,
    vuelto_entregado, fecha_hora_pago)
  SELECT v.id, v.turno_caja_id,
    CASE WHEN v.id % 4 = 0 THEN 'YAPE' WHEN v.id % 4 = 1 THEN 'PLIN' WHEN v.id % 4 = 2 THEN 'TARJETA' ELSE 'EFECTIVO' END,
    CASE WHEN v.id % 5 = 0 THEN 28.00 ELSE 56.00 END,
    CASE WHEN v.id % 5 = 0 THEN 28.00 ELSE 56.00 END,
    0.00, v.fecha_hora_emision
  FROM ventas v;

  -- Segundo pago parcial para 1 de cada 5 ventas (2,000 pagos extra = 12,000 total)
  INSERT INTO pagos (venta_id, turno_caja_id, metodo_pago, monto_pagado, monto_recibido,
    vuelto_entregado, fecha_hora_pago)
  SELECT v.id, v.turno_caja_id, 'EFECTIVO', 28.00, 30.00, 2.00, v.fecha_hora_emision
  FROM ventas v WHERE v.id % 5 = 0;

  -- 7. 4,000 qr_order_payments
  INSERT INTO qr_order_payments (pedido_id, table_session_id, payment_mode, digital_channel,
    digital_amount, cash_amount, operation_code, status, created_at, version)
  SELECT p.id, p.table_session_id, 'DIGITAL', 'YAPE', 56.00, 0.00,
    'OP-' || p.id,
    CASE WHEN p.id % 40 = 0 THEN 'PENDING_DIGITAL_VERIFY' ELSE 'VERIFIED_AND_SETTLED' END,
    p.fecha_hora_apertura, 0
  FROM pedidos p WHERE p.id <= 4000;

  -- 8. 2,000 reservations
  INSERT INTO reservations (reservation_code, qr_token, contact_name, contact_phone,
    reservation_date_time, party_size, zone_preference, min_consumption, cover_price_per_person,
    amount_due, amount_paid, checkout_amount, credit_used, payment_kind, payment_status,
    status, grace_minutes, created_at, version)
  SELECT 'RES-QA-' || g, 'qr-res-qa-' || g, 'Cliente QA ' || g, '999' || lpad(g::text, 6, '0'),
    now() - ((g % 60) || ' days')::interval + interval '22 hours',
    4, 'VIP', 250.00, 0.00, 250.00, 250.00, 250.00, 0.00, 'CONSUMABLE', 'PAID',
    CASE WHEN g > 1950 THEN 'CONFIRMED' ELSE 'COMPLETED_CHECKIN' END,
    30, now() - ((g % 60) || ' days')::interval, 0
  FROM generate_series(1, 2000) AS g;
END $$;

COMMIT;
ANALYZE;
