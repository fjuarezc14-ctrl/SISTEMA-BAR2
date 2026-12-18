# Reporte de Fase 4 — Concurrencia, Condiciones de Carrera y Casos Extremos

- **Rama:** `qa/pre-prod-audit` (sobre Lote 1 + Lote 2, sin modificar `src/main`)
- **Fecha de ejecución:** 2026-12-18
- **Base de datos real:** PostgreSQL 16 QA aislado (`bar-database-qa`, puerto `19182`, `hikari.maximum-pool-size=20`)
- **Suite:** [QaPhase4ConcurrencyAndEdgeCasesTest.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/test/java/com/percy/cursos/integration/QaPhase4ConcurrencyAndEdgeCasesTest.java)
- **Evidencias:** [tc-f4-concurrency.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f4/tc-f4-concurrency.log) · [postgres-qa.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f4/postgres-qa.log)
- **Estado de la Fase 4:** `FALLIDA` *(se confirmaron **2 defectos reales de concurrencia** `QA-023` y `QA-024`; `0` deadlocks `40P01` en PostgreSQL 16; `0` errores HTTP `500`)*

---

## 1. Métricas de Concurrencia y Resiliencia

- **Errores HTTP `500` en toda la suite:** **`0`** (100 % de colisiones e inputs inválidos devolvieron `400`/`409` controlados).
- **Deadlocks PostgreSQL (`40P01`) / `ERROR:` / `FATAL:` en [postgres-qa.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f4/postgres-qa.log):** **`0`**.
- **Resultado por método en [tc-f4-concurrency.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f4/tc-f4-concurrency.log):** `11` ejecutados, `9` en verde en la última corrida (`tcF402b` falló previamente en corrida `task-916` por condición de carrera no determinista), `2` fallos (`tcF404` por defecto real `QA-023`, `tcF405` por precondición `CAJA-PUERTA` en fixture de test).

---

## 2. Resultados por Caso de Prueba

| Caso | Escenario | Hilos | Resultado | Evidencia / Hallazgo |
|---|---|---|---|---|
| **`TC-F4-01a`** | Descuento simultáneo del último producto (`stock=1`) | `10` | **`PASS`** | Exactamente `1` pedido aprobado (`201`), `stockActual == 0`, `0` oversell, `0` `500`. |
| **`TC-F4-01b`** (`HIP-06b`) | Consumo concurrente de insumo compartido entre 2 cócteles (`30` u., `10`/u.) | `10` | **`PASS`** | `@Version` optimista evita oversell (`1..3` aprobados, stock final exacto `>= 0`), `0` `500`. |
| **`TC-F4-02a`** | Creación simultánea de pedidos sobre la misma mesa `LIBRE` | `8` | **`PASS`** | Exactamente `1` pedido activo creado en la mesa, `0` `500`. |
| **`TC-F4-02b`** (`HIP-06a`) | Carrera `closeSession` vs `placeOrderBySession` (5 rondas) | `2` | **`FAIL` (intermitente)** | **`QA-024` (`S1`):** En corrida `task-916`, `placeOrderBySession` dejó `1` pedido activo huérfano sobre mesa `LIBRE` con `TableSession.CLOSED` (`pedidos=1`); en `task-939` pasó por timing. |
| **`TC-F4-03`** (`HIP-04`) | Anulación simultánea de la misma venta (`PESSIMISTIC_WRITE`) | `5` | **`PASS`** | Exactamente `1` anulación `200 OK`; stock y `TurnoCaja` revertidos una sola vez. |
| **`TC-F4-04`** (`HIP-06c`) | `10` cobros POS simultáneos en el mismo `TurnoCaja` (productos distintos) + `5` cobros al mismo pedido | `10` / `5` | **`FAIL`** | **`QA-023` (`S1`):** `9/10` cobros simultáneos en el mismo turno fallaron con `409 Conflict` (`ObjectOptimisticLockingFailureException` en `TurnoCaja` / `ReceiptSeriesCounter`). `0` correlativos duplicados. |
| **`TC-F4-05`** | `10` emisiones concurrentes para cuota `3` + `10` escaneos del mismo ticket QR | `10` | **`BLOQUEADO` (fixture)** | Precondición `409` (*"abre tu turno en CAJA-PUERTA"*): `openPhysicalShift` usó clave JSON `"registerCode"` en lugar de `"cashRegisterCode"`. Pendiente de re-ejecución. |
| **`TC-F4-06a`** | Reservas públicas concurrentes mismo teléfono/mesa/día | `6` | **`PASS`** | Exactamente `1` reserva creada (`201`), `0` duplicados. |
| **`TC-F4-06b`** | Traslado cruzado simultáneo `Mesa A -> B` vs `Mesa B -> A` (3 rondas) | `2` | **`PASS`** | `0` deadlocks `40P01`, `0` `500`. |
| **`TC-F4-06c`** | Doble `claim` simultáneo de `TableSession` (`mesero1` vs `mesero2`) | `2` | **`PASS`** | Exactamente `1` mozo asignado (`200`). |
| **`TC-F4-07`** | `6` envíos QR concurrentes con el mismo `operationCode` Yape/Plin | `6` | **`PASS`** | Exactamente `1` aceptado (`201`). |
| **`TC-F4-08`** | Carrera `expireNoShowReservations` vs `check-in-all` | `2` | **`PASS`** | Estado final coherente, `0` `500`. |
| **`TC-F4-09`** | Edge cases (carrito vacío, `0`/`-1`/`MAX_VALUE`, DNI inválido, 0B/polyglot PHP, desactivar último `ADMIN`) | `1` | **`PASS`** | Todos rechazados con `4xx` controlado, `0` `500`. |

---

## 3. Defectos Confirmados en Fase 4

- **`QA-023` (`S1` Crítica — `M05`/`M06`):** Contención por bloqueo optimista (`@Version`) en `TurnoCaja` / `ReceiptSeriesCounter` durante cobros concurrentes en un mismo turno. Rechaza `9/10` ventas simultáneas con `409 Conflict` (*"Otra operación modificó este registro al mismo tiempo"*), degradando la disponibilidad operativa en horas pico (aunque preserva la unicidad de correlativos).
- **`QA-024` (`S1` Crítica — `M02`/`M04`):** Condición de carrera entre `TableSessionService.closeSession` y `PublicKioskService.placeOrderBySession` bajo `READ_COMMITTED` sin bloqueo pesimista mutuo (`PESSIMISTIC_WRITE`) sobre `TableSession`/`Mesa`, permitiendo crear un pedido activo huérfano cuando la sesión se cierra simultáneamente.

---

## 4. Limitaciones y Pendientes

- **`TC-F4-05`** quedó sin evaluación efectiva de sobreventa en puerta/escaneo QR por el nombre de campo JSON en el helper `openPhysicalShift` (`"registerCode"` vs `"cashRegisterCode"`).
- La prueba de concurrencia se ejecutó con `MockMvc` multi-hilo contra PostgreSQL 16 real (`hikari.maximum-pool-size=20`); en **Fase 8** se complementará con tráfico HTTP real vía Nginx usando **k6**.
