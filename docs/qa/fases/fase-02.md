# Reporte de Fase 2 — Base de Datos, Flyway, Índices e Integridad de Esquema

- **Rama:** `qa/pre-prod-audit` (sobre commit `41fae18`)
- **Fecha de ejecución:** 2026-12-18
- **Estado de la Fase 2:** `FALLIDA` *(Flyway, `ddl-auto=validate`, idempotencia y `apertura.sql` aprobados; falla por `ReservationSchemaUpdater` incompatible con usuario DML-only `HIP-07`, ausencia de constraints CHECK/UNIQUE en columnas críticas, 57 FKs sin índice y problema severo N+1 `HIP-11`)*

---

## 1. Resultados por Caso de Prueba (`TC-F2-01` a `TC-F2-06`)

| Caso | Descripción | Resultado | Métricas / Evidencia Real | Archivo de Evidencia |
|---|---|---|---|---|
| **TC-F2-01** | Flyway `V1__baseline.sql` + `ddl-auto=validate` en BD virgen | `PASS` | Flyway aplicó `1 - baseline` en `0.363 s`; Hibernate validó esquema y arrancó `JaranaBarApplication` en `9.117 s` sin errores (2 warnings JPA/Dialect). | [tc-f2-01-flyway-validate.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-01-flyway-validate.log) |
| **TC-F2-02** | Arranque `prod` con usuario DB solo DML (`HIP-07`) | `FAIL` | `DML_ONLY_RC=1`: `ReservationSchemaUpdater.run:23` falla con `PSQLException: ERROR: must be owner of table reservations` al intentar `ALTER TABLE` en cada boot. | [tc-f2-02-dml-only.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-02-dml-only.log) |
| **TC-F2-03** | Idempotencia de inicialización tras 2 reinicios | `PASS` | Conteos idénticos antes y después de 2 reinicios (`roles:5`, `users:1`, `cajas:5`, `pay_settings:2`, `zones:4`, `tables:9`, `MATCH=True`). | [tc-f2-03-idempotencia.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-03-idempotencia.log) |
| **TC-F2-04** | Prueba seca de `scripts/apertura.sql` y bloqueo de re-ejecución | `PASS` | Run 1 (`RC=0`): cargó `22` mesas, `104` productos, `110` recetas y **preservó** `B001=42`, `T001=15`, `prov=1`. Run 2 (`RC=3`): bloqueado por `taita_apertura_v1`. | [tc-f2-04-apertura.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-04-apertura.log) |
| **TC-F2-05** | Auditoría de esquema (`37` tablas reales) y constraints negativos | `FAIL` | `0` columnas monetarias no-`numeric`. Sin embargo, la BD **permite**: `productos.stock_actual < 0`, `productos.precio_venta < 0`, `mesas.qr_token` duplicado y `receta_insumos.cantidad <= 0`. Además existen **`57` FKs sin índice** en columna hija. | [tc-f2-schema-audit.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-schema-audit.log), [tc-f2-05-constraints.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-05-constraints.log) |
| **TC-F2-06** | Dataset sintético (`10k` pedidos/ventas, `25k` detalles, `12k` pagos, `4k` QR, `3k` sesiones, `2k` reservas) + `EXPLAIN` + N+1 | `FAIL` | **7 de 8** consultas críticas realizan `Seq Scan` (`0.4–5.4 ms` en 10k filas). **N+1 severo medido con `SHOW_SQL=true`:** `GET /api/v1/productos` = `21` SQL; `GET /api/v1/pedidos/barra/fifo` = **`174` SQL**; `GET /api/v1/reports/sales` = **`6,506` SQL** en 1 petición. | [tc-f2-06-explain.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-06-explain.log), [tc-f2-06-nplus1.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f2/tc-f2-06-nplus1.log) |

---

## 2. Hallazgos Confirmados en Fase 2

| ID | Severidad | Hipótesis | Descripción con evidencia reproducible |
|---|---|---|---|
| **`QA-011`** | **`S1` (Crítica)** | Confirma `HIP-07` | `ReservationSchemaUpdater` ejecuta DDL `ALTER TABLE` en cada arranque incluso en `prod`, impidiendo usar usuario DB de mínimo privilegio (`ERROR: must be owner of table reservations`) y generando locks `ACCESS EXCLUSIVE`. |
| **`QA-012`** | **`S2` (Media)** | *Nuevo* | **Ausencia de constraints defensivos en BD:** PostgreSQL permite insertar `stock_actual < 0`, `precio_venta < 0`, `receta_insumos.cantidad <= 0` y `mesas.qr_token` duplicado (la defensa recae 100% en Java). |
| **`QA-013`** | **`S2` (Media)** | Confirma `HIP-11` | **`57` FKs sin índice** en columna hija y `Seq Scan` en 7/8 consultas críticas (`detalle_pedidos`, `pedidos`, `ventas`, `pagos`, `qr_order_payments`, `table_sessions`, `mesas`). |
| **`QA-014`** | **`S1` (Crítica)** | Confirma `HIP-11` | **Problema N+1 severo en Hibernate:** `GET /api/v1/reports/sales` (30 días) disparó **`6,506` consultas SQL** en una sola petición y `GET /api/v1/pedidos/barra/fifo` (polling cada 10s) disparó **`174` consultas SQL**. |
| **`QA-015`** | **`S3` (Baja)** | *Nuevo* | Warnings en arranque `prod`: `spring.jpa.open-in-view` habilitado por defecto (mantiene conexiones DB abiertas durante renderizado) y `PostgreSQLDialect` explícito deprecado (`HHH90000025`). |

---

## 3. Limitaciones

- La medición `EXPLAIN` se realizó sobre dataset sintético de 10,000 ventas en memoria compartida de contenedor (`0.4–5.4 ms`); en discos productivos con >100k filas los `Seq Scan` y los `6,506` SQL de `reports/sales` escalarán linealmente hacia timeouts.
