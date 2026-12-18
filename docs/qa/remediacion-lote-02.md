# Reporte de Remediación Controlada — Lote 2 (JaranaBar / BAR-v4)

- **Rama:** `qa/pre-prod-audit`
- **Modalidad:** B (remediación focalizada previa autorización con decisiones comerciales confirmadas `D1`–`D4`, `QA-001`, `QA-020`, `QA-021`)
- **Fecha:** 2026-12-18
- **Entorno de verificación:** PostgreSQL 16 QA aislado (`bar-v4-qa` / `bar-database-qa`, puerto `19182`), sin impacto en desarrollo (`bar-database`, `bar-backend`, `bar-frontend`).

---

## 1. Comparación Antes y Después por Hallazgo Intervenido

| ID | Regla / Decisión | Antes (Fase 0 / Fase 3) | Después (Lote 2) | Archivos modificados | Estado |
|---|---|---|---|---|---|
| **`QA-016`** (`S0`) | **D1 (Opción A)** | `WaiterShift.finish()` cerraba directo a `CLOSED`; si `openingFloat` provenía de caja (`floatGivenBy != null`), `CAJA-01` quedaba descuadrada en `waiterCashAdjustment = -openingFloat`. | `WaiterShift.finishPendingHandover(...)` transiciona a `PENDING_HANDOVER` cuando `floatGivenBy != null && openingFloat > 0`. `TurnoCajaService.cerrarTurnoConArqueoCiego()` bloquea cerrar la última caja física si existen rendiciones pendientes (`forzarCierre=true` como escape explícito). | `WaiterShift.java`, `WaiterShiftService.java`, `TurnoCajaService.java` | **`RESUELTO`** |
| **`QA-017`** (`S1`) | **D2 (Modelo mixto)** | `TurnoCajaService.anyShiftOpen()` incluía `CAJA-DIGITAL`, habilitando operaciones de salón con todas las cajas físicas cerradas. | `anyShiftOpen()` excluye registros virtuales (`!isVirtualChannel()`). Nuevo `isOperationOpenFor(Usuario)` autoriza si hay caja física abierta **o** si `waiterPersonalShiftEnabled=true` y el usuario actual tiene su propio `WaiterShift.OPEN`. | `TurnoCajaService.java`, `CajaController.java`, `PedidoController.java` | **`RESUELTO`** |
| **`QA-018`** (`S1`) | **Crédito 100 %** | `VentaService.resolveOpenShiftOfSale()` exigía `pagos` no vacío; una venta `totalVenta=0.00` cubierta 100 % con `reservationCredit > 0` fallaba con `409` al intentar anularla. | `resolveOpenShiftOfSale()` valida ventas legítimas 100 % crédito (`pagos.isEmpty()`, `totalVenta == 0`, `reservationCredit > 0`) contra `venta.getTurnoCaja()` abierto; además `anularVenta()` adquiere `findByIdForUpdate` (`PESSIMISTIC_WRITE`). | `VentaRepository.java`, `VentaService.java` | **`RESUELTO`** |
| **`QA-019`** (`S1`) | **D3 (Opción A)** | `ShiftAutoCloseService` omitía `CAJA-DIGITAL` y `VentaService` permitía anular comprobantes digitales emitidos 15 días atrás (`200 OK`). | `ShiftAutoCloseService.closeAllOpenShifts()` cierra `CAJA-DIGITAL` al corte 06:00 `America/Lima` (conteo/diferencia `0.00`, idempotente). `VentaService` bloquea (`409`) anulaciones de `CAJA-DIGITAL` anteriores al inicio de la jornada operativa vigente (06:00 `America/Lima`). | `ShiftAutoCloseService.java`, `VentaService.java` | **`RESUELTO`** |
| **`QA-022`** (`S2`) | **D4** | `WaiterShiftService.open()` ignoraba `BusinessProfile.waiterPersonalShiftEnabled=false` (`201 Created`). | `WaiterShiftService.open()` consulta `BusinessProfileRepository` (default `false` si no existe registro) y rechaza con `409 Conflict` cuando está deshabilitado; mantiene permitido cerrar y rendir turnos existentes. | `WaiterShiftService.java` | **`RESUELTO`** |
| **`QA-001`** (`S3`) | **Aprobada** | `PedidoService` permitía `PENDIENTE -> LISTO`, mientras `PedidoPreparationTest` esperaba `ConflictException`. | Se confirma la regla `PENDIENTE -> LISTO` directo en barra (conservando `EN_PREPARACION` opcional) y se actualiza `PedidoPreparationTest.legacyProductsStillRequirePreparation` (`3/3 PASS`). | `PedidoPreparationTest.java` | **`RESUELTO`** |
| **`QA-020`** (`S2`) | **Aprobada** | `PedidoService.anularItem()` reponía stock incluso para ítems `ENTREGADO`. | `anularItem()` únicamente repone existencias cuando `"PENDIENTE".equalsIgnoreCase(detalle.getEstadoPreparacion())`. Ítems `EN_PREPARACION`, `LISTO` o `ENTREGADO` no reponen inventario automáticamente. | `PedidoService.java` | **`RESUELTO`** |
| **`QA-021`** (`S2`) | **Aprobada** | `/api/v1/productos/stock-bajo` usaba `<=` y `/api/v1/reports/inventory` usaba `<`, omitiendo productos en el límite exacto (`stockActual == stockMinimo`). | `ReportService.inventory()` unificado a `<=` (`stockActual <= stockMinimo`), alineado con `ProductoService`. | `ReportService.java` | **`RESUELTO`** |

---

## 2. Evidencias de Cuadre Financiero e Integridad de Inventario

- **Cuadre financiero (`QaPhase3BusinessInvariantsTest` — `11/11 PASS`):**
  - `tcF301`: Sencillo `S/ 100.00` de `CAJA-01` a `mesero1` -> cierre pasa a `PENDING_HANDOVER` (`receivedBy` nulo) -> caja física mantiene trazabilidad sin cierre ficticio; tras `receive` en caja, `waiterCashAdjustment == 0.00`.
  - `tcF302`: Con todas las cajas físicas cerradas y tras `ShiftAutoCloseService.closeAllOpenShifts()` (incl. segunda ejecución idempotente `= 0`), `hay-turno-abierto` reporta `false`; al habilitar `waiterPersonalShiftEnabled=true` y abrir turno de `mesero2`, `mesero2` obtiene `true` y `mesero1` (sin turno) obtiene `false`.
  - `tcF303`: Venta `totalVenta=0.00` cubierta 100 % con crédito de reserva (`reservationCredit > 0`) se anula en su turno abierto (`200 OK`), restaura `creditUsed = 0.00` y bloquea doble anulación (`409`).
  - `tcF304`: Venta emitida en `CAJA-DIGITAL` retrotraída 15 días es bloqueada al intentar anular hoy (`409 Conflict`).
  - `tcF309`: Pago mixto (`EFECTIVO 300.00` con recibido `350.00` + `YAPE 400.00`) cuadra `subtotal + igv == totalVenta (700.00)`, actualiza `totalEfectivoSistema = 300.00` y `totalYapeSistema = 400.00` en `TurnoCaja`, y genera `.xlsx` (`PK`) y `.pdf` (`%PDF-`) válidos.
- **Integridad de inventario:**
  - `tcF306`: Anular ítem `ENTREGADO` mantiene `stockActual` sin reposición ficticia (`initialStock - 1`).
  - `tcF306b_tcF310`: Productos con receta (`preparadoPorReceta=true`) descuentan insumos compartidos al crear pedido (`stockBefore - 1 == stockAfter`).
  - `tcF307`: Producto con `stockActual == stockMinimo` aparece consistentemente en `/api/v1/productos/stock-bajo` y `/api/v1/reports/inventory`.

---

## 3. Regresión y Cobertura Actualizada

### Backend (`qa-artifacts/lote2/lote2-final-be.log`, `qa-artifacts/lote2/jacoco.csv`)
- **Total ejecutado:** **`113` pruebas** (`0` fallos, `0` errores, `0` omitidas — `BUILD SUCCESS` en `01:07 min` contra PostgreSQL 16 QA limpio).
- **Cobertura JaCoCo 0.8.12:**
  - Instrucciones: **`80.06 %`** (`30,565 / 38,178`)
  - Ramas: **`61.72 %`** (`1,880 / 3,046`)
  - Líneas: **`82.74 %`** (`5,979 / 7,226`)
  - Métodos: **`77.32 %`** (`1,776 / 2,297`)
- **Pruebas existentes actualizadas por regla comercial aprobada:**
  1. `PedidoPreparationTest.legacyProductsStillRequirePreparation` — actualizada por aprobación de **`QA-001`** (`PENDIENTE -> LISTO` directo).
  2. `JaranaBarFlujoE2ETest.testCicloEntregadoYEstaciones` — actualizada por aprobación de **`D2 (QA-017)`**: la prueba creaba comanda de salón sin turno físico abierto (antes pasaba por `CAJA-DIGITAL` abierta); ahora abre `CAJA-01` al inicio del caso y la cierra al finalizar.

### Frontend (`qa-artifacts/lote2/lote2-fe-test.log`, `qa-artifacts/lote2/lote2-fe-build.log`)
- **Vitest (`ng test --watch=false --coverage --exclude='src/app/pages/barra/barra.spec.ts' --exclude='src/app/pages/caja/caja.spec.ts'`):** `16` archivos / **`71` tests en verde** (`PARCIAL` por exclusión de los 2 specs preexistentes de `QA-002`).
- **Cobertura V8:** `Lines 27.23 %`, `Branches 26.39 %`, `Functions 22.46 %`, `Statements 20.74 %`.
- **Build de producción (`npm run build`):** `PASS` (`FE_BUILD_RC=True`).

---

## 4. Hallazgos Pendientes Preservados y Riesgos Residuales

- **`QA-004` (`PARCIAL`):** Backend en `0 CRITICAL` (`tomcat 11.0.30`), restan `22 HIGH` en Jackson/OS Ubuntu.
- **`QA-005` (`PARCIAL`):** Frontend en `13 HIGH` tras `nginxinc/nginx-unprivileged:1.28-alpine`, pero persisten `6 CRITICAL` en `nginx 1.28.2-r1` upstream sin parche disponible en Alpine 3.23.
- **`QA-014` (`PARCIAL`):** `/productos` y `/reports/sales` optimizados, pero `/barra/fifo` sigue en `27` consultas SQL (objetivo `<= 4`).
- **`QA-002`, `QA-003`, `QA-006`, `QA-007`, `QA-008`, `QA-009` (`ABIERTO`):** Fuera de alcance de Lote 2; se conservan abiertos para su ciclo correspondiente.
- **Pendiente de Fase 3/4/6:**
  - **Riesgo de `forzarCierre=true` con rendiciones `PENDING_HANDOVER` (`QA-016`):** El parámetro `forzarCierre=true` en `TurnoCajaService.cerrarTurnoConArqueoCiego()` permite cerrar la última caja física aun con efectivo/sencillo de mozo pendiente de recepción; si se utiliza sin conciliación posterior, queda pendiente el ingreso físico del sencillo hasta la apertura y `receive` en el siguiente turno. Requiere verificación contable explícita en el siguiente turno y control operativo/auditoría.
  - **Verificación E2E en navegador (Fase 6):** Confirmar en las interfaces Angular (`/caja`, `/caja/turnos`, `/caja/mi-turno`, `/mesas`, `/barra`) el soporte visual y operativo completo de `PENDING_HANDOVER`, modelo mixto `D2` (`isOperationOpenFor`) y bloqueo `D4` (`waiterPersonalShiftEnabled=false`).
  - Validar comportamiento multi-zona horaria explícito con JVM en `TZ=UTC` vs `America/Lima` (`TC-F3-08`), casos diferidos `TC-F3-03a/06b/07c-e/11A-D` y pruebas de concurrencia real bajo carga en **Fase 4**.
