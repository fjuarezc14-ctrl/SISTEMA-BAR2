# Plan de Implementación — Apertura de Caja Mejorada + Turno Independiente por Mozo

Base: `main` en `553766a` (Fases 1–4 completas). Reglas: [constitution.md](file:///c:/MyProjects/BAR-V4/BAR-v4/constitution.md) (código nuevo en inglés, comentarios en español, sin Swagger, sin secretos, sin `catch` vacíos, Conventional Commits, **no hacer commit/push sin autorización del Tech Lead**).

---

## 1. Diagnóstico del estado actual

| Área | Hoy | Problema |
| :--- | :--- | :--- |
| Apertura ([AperturaCajaRequest.java](file:///c:/MyProjects/BAR-V4/BAR-v4/backend/src/main/java/com/percy/cursos/dto/AperturaCajaRequest.java)) | Solo `fondoInicial` + `cashRegisterId` | Sin fondo sugerido, sin conteo por denominación, sin continuidad con el turno anterior, sin bitácora |
| Turno ([TurnoCaja.java](file:///c:/MyProjects/BAR-V4/BAR-v4/backend/src/main/java/com/percy/cursos/model/TurnoCaja.java)) | Un turno por cajero y por caja | El mozo no tiene turno ni sencillo propio |
| Efectivo QR ([QrOrderWorkflowService.java](file:///c:/MyProjects/BAR-V4/BAR-v4/backend/src/main/java/com/percy/cursos/service/QrOrderWorkflowService.java)) | `collectCashInTable` → `COLLECTED_BY_WAITER` → `settleCashInRegister` orden por orden | El cajero liquida una a una; nadie ve cuánto efectivo lleva cada mozo; el vuelto no tiene origen definido; descuadres sin responsable |
| Modal de apertura ([caja.html](file:///c:/MyProjects/BAR-V4/BAR-v4/frontend/src/app/pages/caja/caja.html), `modalApertura`) | Un input numérico | Propenso a errores de tipeo |

## 2. Supuestos (cambiarlos si el Tech Lead indica otra cosa)

1. El **fondo de sencillo del mozo es opcional** (puede ser S/ 0.00 pero se recomienda).
2. Al cerrar, el mozo **entrega todo el efectivo cobrado + el sencillo** al cajero (sin retener propinas en el sistema).
3. Los pagos **digitales siguen validándose** como hoy (cajero, admin o mozo asignado) y **no** pasan por el efectivo del mozo.
4. El mozo solo cobra efectivo vía órdenes QR (el POS tradicional lo sigue cobrando el cajero).

## 3. Arquitectura objetivo

```mermaid
flowchart LR
    A["Admin configura fondo sugerido por caja"] --> B["Cajero abre turno: conteo por denominación + continuidad"]
    B --> C["Cajero entrega sencillo a mozo"]
    C --> D["Mozo abre WaiterShift con fondo"]
    D --> E["Cobra efectivo QR en mesa y da vuelto de su fondo"]
    E --> F["Mozo cierra: arqueo ciego"]
    F --> G["Cajero recibe un solo monto (WaiterHandover)"]
    G --> H["Se generan Venta+Pago en el turno del cajero"]
    H --> I["Consolidado y Reportes por mozo"]
```

**Decisión de modelado:** se crea una entidad **separada `WaiterShift`** (no se reutiliza `TurnoCaja`) para no romper las reglas existentes de "una caja = un turno abierto", el arqueo ciego del cajero ni el Consolidado.

## 4. Modelo de datos (todo nullable o con default; compatible con PostgreSQL 16)

### 4.1 Modificaciones
* `cash_registers`: `suggested_opening_float` (`DECIMAL(10,2)`, null), `opening_tolerance` (`DECIMAL(10,2)`, default `5.00`).
* `turnos_caja`: `opening_expected_float` (null), `opening_difference` (null), `opening_note` (`VARCHAR(200)`), `previous_shift_id` (null), `handover_from_user_id` (FK `usuarios`, null), `opening_denominations` (`TEXT` JSON, null), `opening_authorized_by_id` (FK `usuarios`, null).
* `qr_order_payments`: `waiter_shift_id` (FK, null) asignado al confirmar cobro en mesa; `handover_id` (FK, null) asignado al rendir.
* `roles`: sin cambios (los mozos ya son `ROLE_MESERO`).

### 4.2 Nuevas entidades (nombres en inglés)
1. **`WaiterShift`** (`waiter_shifts`): `id`, `waiter` (`Usuario`), `status` (`OPEN`, `PENDING_HANDOVER`, `HANDED_OVER`, `FORCE_CLOSED`), `openedAt`, `closedAt`, `openingFloat`, `floatGivenBy` (`Usuario`, null), `cashCollectedTotal`, `changeGivenTotal`, `countedCash` (null), `difference` (null), `openingDenominations` (TEXT), `closingDenominations` (TEXT), `@Version`.
2. **`WaiterHandover`** (`waiter_handovers`): `id`, `waiterShift`, `receivedBy` (`Usuario` cajero), `cashierShift` (`TurnoCaja`), `expectedCash`, `countedCash`, `difference`, `note`, `createdAt`.
3. **`CashAuditEvent`** (`cash_audit_events`): `id`, `eventType` (`SHIFT_OPENED`, `OPENING_DIFFERENCE`, `FLOAT_GIVEN`, `WAITER_SHIFT_OPENED`, `WAITER_HANDOVER`, `FORCE_CLOSE`…), `actor`, `targetUser`, `cashRegister`, `amount`, `detail` (`VARCHAR(300)`), `createdAt`.
4. **Un solo `WaiterShift` en `OPEN` por mozo**: validar en servicio + `@Version`.

## 5. Reglas de negocio

### 5.1 Apertura de caja (cajero)
1. **Fondo sugerido:** si `suggested_opening_float` existe, el frontend lo precarga. Si `|fondoContado − sugerido| > tolerancia` se exige `opening_note` y **PIN de admin** (`opening_authorized_by`). Reutilizar el patrón `validarPinAdmin` de [PedidoService.java](file:///c:/MyProjects/BAR-V4/BAR-v4/backend/src/main/java/com/percy/cursos/service/PedidoService.java) (con `LoginAttemptService`).
2. **Continuidad:** `previous_shift_id` = último turno CERRADO de esa caja. `opening_expected_float` = `conteoEfectivoCiego` del turno previo. Si difiere del fondo contado → se guarda `opening_difference` y evento `OPENING_DIFFERENCE`.
3. **Conteo por denominación:** el cliente envía `denominations` (`{"200":1,"100":2,"0.50":4}`); el backend **recalcula el total** y rechaza (400) si no coincide con `fondoInicial`.
4. **Pre-chequeos** (`GET /api/v1/caja/opening-checklist?cashRegisterId=`): avisos no bloqueantes — cuentas pendientes del turno anterior, órdenes QR sin liquidar, QRs Yape/Plin sin configurar, evento activo (solo `CAJA-PUERTA`).
5. Se mantiene: una caja = un turno abierto; un usuario = un turno abierto.

### 5.2 Turno del mozo
1. `POST /api/v1/waiter-shifts/open` (`ROLE_MESERO`): `openingFloat` ≥ 0, `denominations` opcional. Un solo `OPEN` por mozo.
2. **Entrega de sencillo (opcional):** `POST /api/v1/waiter-shifts/{id}/float` (`ROLE_CAJERO`/`ROLE_ADMIN`) registra `floatGivenBy` y deja evento `FLOAT_GIVEN` para trazabilidad.
3. **Cobro en mesa:** `collectCashInTable` exige `WaiterShift` abierto del mozo (409 con mensaje claro). Guarda `waiter_shift_id`, suma `cashCollectedTotal` y `changeGivenTotal` (= `cashReceived − cashAmount`). Si el vuelto supera el efectivo disponible (`openingFloat + cashCollectedTotal − changeGivenTotal`) → 409 "sencillo insuficiente".
4. **Saldo propio:** `GET /api/v1/waiter-shifts/me` devuelve solo datos del propio turno; **no** muestra el esperado del arqueo mientras está `OPEN`; ningún mozo ve saldos ajenos.
5. **Rendición:** `POST /api/v1/waiter-shifts/{id}/close` con `countedCash` + `denominations`. Bloquea (409) si hay órdenes QR del mozo en `PENDING_WAITER_CASH` o `PENDING_DIGITAL_VERIFY`. Calcula `difference = countedCash − (openingFloat + cashCollectedTotal − changeGivenTotal)`; estado → `PENDING_HANDOVER`.
6. **Recepción por cajero:** `POST /api/v1/waiter-shifts/{id}/receive` (requiere turno de caja física abierto del cajero): crea `WaiterHandover`, liquida **en lote** todas las órdenes `COLLECTED_BY_WAITER` de ese `WaiterShift` reutilizando `VentaService.recordQrOrderSale` (misma lógica de correlativos), suma el efectivo al turno del cajero y marca `HANDED_OVER`. Transacción única: si algo falla, nada se persiste. Dos cajeros recibiendo el mismo turno → uno recibe 409 (`@Version`).
7. **Cierre forzado (admin):** `POST /api/v1/waiter-shifts/{id}/force-close` con motivo obligatorio y PIN de admin; evento `FORCE_CLOSE`.
8. **Compatibilidad:** mantener `settle-cash` por orden para órdenes legacy sin `WaiterShift`.

## 6. API nueva / modificada

| Método | Ruta | Roles | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/caja/opening-checklist` | ADMIN, CAJERO, HOST | Pre-chequeos y continuidad |
| `POST` | `/api/v1/caja/abrir` (modificado) | ADMIN, CAJERO, HOST | Acepta `denominations`, `openingNote`, `adminPin` |
| `PUT` | `/api/v1/cash-registers/{id}` (modificado) | ADMIN | Acepta `suggestedOpeningFloat`, `openingTolerance` |
| `POST` | `/api/v1/waiter-shifts/open` | MESERO | Abre turno de mozo |
| `GET` | `/api/v1/waiter-shifts/me` | MESERO | Saldo y órdenes propias |
| `GET` | `/api/v1/waiter-shifts/pending-handover` | CAJERO, ADMIN | Rendiciones por recibir |
| `POST` | `/api/v1/waiter-shifts/{id}/float` | CAJERO, ADMIN | Entrega de sencillo |
| `POST` | `/api/v1/waiter-shifts/{id}/close` | MESERO (dueño), ADMIN | Rendición con arqueo ciego |
| `POST` | `/api/v1/waiter-shifts/{id}/receive` | CAJERO, ADMIN | Recibir y liquidar en lote |
| `POST` | `/api/v1/waiter-shifts/{id}/force-close` | ADMIN | Cierre forzado |
| `GET` | `/api/v1/cash-audit-events` | ADMIN | Bitácora con filtros |

Errores con mensajes genéricos y amigables (constitución §4) y log estructurado `event=... key=value`.

## 7. Frontend (Angular 22, standalone, signals, `@if`/`@for`, CSS "Warm Gastro-Editorial", modo oscuro)

1. **Modal de apertura mejorado** en [caja.ts](file:///c:/MyProjects/BAR-V4/BAR-v4/frontend/src/app/pages/caja/caja.ts) / [caja.html](file:///c:/MyProjects/BAR-V4/BAR-v4/frontend/src/app/pages/caja/caja.html): caja con ocupación, fondo sugerido precargado, **contador por denominaciones** táctil con total en vivo, bloque "turno anterior" con diferencia, nota + PIN de admin si excede tolerancia, lista de avisos del checklist.
2. **Componente reutilizable** `cash-denomination-counter` (apertura de caja, apertura de mozo y rendición).
3. **Pantalla `/mozo/turno`** (`ROLE_MESERO`, lazy): abrir turno, ver saldo propio, "Rendir caja" con conteo ciego. Banner en `/comandas` y `/mesas` si el mozo no tiene turno abierto.
4. **Panel en `/caja`:** pestaña "Rendiciones de mozos" (pendientes, conteo, diferencia, botón recibir).
5. **`/settings`:** editar fondo sugerido y tolerancia por caja.
6. **Bitácora** (solo ADMIN) en `/settings` o `/reportes`.
7. Actualizar [auth.service.ts](file:///c:/MyProjects/BAR-V4/BAR-v4/frontend/src/app/services/auth.service.ts) (`puedeAccederARuta`), [app.routes.ts](file:///c:/MyProjects/BAR-V4/BAR-v4/frontend/src/app/app.routes.ts) y [navegacion.spec.ts](file:///c:/MyProjects/BAR-V4/BAR-v4/frontend/src/app/guards/navegacion.spec.ts).
8. Todo lazy para no inflar el bundle inicial.

## 8. Consolidado y Reportes
* [ConsolidatedSummaryService.java](file:///c:/MyProjects/BAR-V4/BAR-v4/backend/src/main/java/com/percy/cursos/service/ConsolidatedSummaryService.java): secciones "Efectivo en manos de mozos" y "Rendiciones recibidas".
* [ReportService.java](file:///c:/MyProjects/BAR-V4/BAR-v4/backend/src/main/java/com/percy/cursos/service/ReportService.java): nuevo tipo `WAITER_CASH` (fondo, cobrado, vuelto, rendido, diferencia por mozo) y columna `openingDifference` en multicaja; exportables vía [ReportExportService.java](file:///c:/MyProjects/BAR-V4/BAR-v4/backend/src/main/java/com/percy/cursos/service/ReportExportService.java).

## 9. Fases (verificar y reportar al terminar cada una)

| Fase | Contenido | Verificación |
| :--- | :--- | :--- |
| **A** | Apertura mejorada: campos, denominaciones, continuidad, checklist, PIN admin, bitácora + UI del modal y `/settings` | Tests: diferencia > tolerancia sin PIN → 409; denominaciones inconsistentes → 400; continuidad correcta |
| **B** | `WaiterShift`, apertura/cierre, validación de sencillo, saldo propio + UI `/mozo/turno` | Tests: un solo OPEN por mozo; cobro sin turno → 409; vuelto > disponible → 409; mozo no ve saldo ajeno |
| **C** | `WaiterHandover`, recepción en lote, panel en `/caja`, cierre forzado | Tests: lote liquida todas las órdenes; arqueo del cajero suma exacto; atomicidad ante fallo; concurrencia → 409 |
| **D** | Consolidado, reportes `WAITER_CASH`, export xlsx/pdf, bitácora UI | Tests de reportes (200 + bytes no vacíos) |
| **E** | Regresión + build + Docker | `./mvnw test`, `ng test`, `npm run build`, `docker compose up -d --build` con 3 servicios `healthy` |

## 10. Criterios de aceptación
* Pruebas existentes (32+ backend, 33+ frontend) siguen en verde.
* Compatible con PostgreSQL 16.
* Arqueo ciego intacto: ningún endpoint nuevo expone totales a quien no corresponde.
* Cero secretos hardcodeados; PIN de admin siempre validado en backend.
* Sin commit ni push sin autorización explícita.
