# Reporte de Fase 3 — Pruebas Unitarias, de Integración, Lógica de Negocio y Errores Silenciosos

- **Rama:** `qa/pre-prod-audit` (sobre commit `41fae18` + Lote 1 + Lote 2)
- **Fecha de actualización:** 2026-12-18 (tras Lote 2 de Remediación Controlada)
- **Estado de la Fase 3:** `PARCIAL` *(Backend `113/113 PASS` en BD QA limpia y 8 hallazgos Lote 2 resueltos; se mantiene `PARCIAL` por regresión Frontend `PARCIAL` al excluir `QA-002` y por los casos `TC-F3-03a`, `TC-F3-06b` sync, `TC-F3-07c/d/e`, `TC-F3-08` y `TC-F3-11A..D` sin evidencia individual ejecutada)*

---

## 1. Cobertura Alcanzada (Post-Lote 2)

- **Backend (`JaCoCo 0.8.12`, corrida completa `113/113` en [lote2-final-be.log](../../qa-artifacts/lote2/lote2-final-be.log)):**
  - **Líneas:** **`82.74 %`** (`5,979 / 7,226`)
  - **Ramas:** **`61.72 %`** (`1,880 / 3,046`)
  - **Instrucciones:** **`80.06 %`** (`30,565 / 38,178`)
  - **Métodos:** **`77.32 %`** (`1,776 / 2,297`)
- **Frontend (`Vitest v8` — `PARCIAL`, excluyendo `barra.spec.ts` y `caja.spec.ts` preexistentes):**
  - **16 archivos / `71` tests en verde** ([lote2-fe-test.log](../../qa-artifacts/lote2/lote2-fe-test.log)): **Lines `27.23 %`**, **Branches `26.39 %`**, **Functions `22.46 %`**, **Statements `20.74 %`**.
  - **`npm run build`:** `PASS` ([lote2-fe-build.log](../../qa-artifacts/lote2/lote2-fe-build.log)).

---

## 2. Resultados de Pruebas Ejecutadas (Post-Lote 2)

### A. Backend (`QaPhase3BusinessInvariantsTest` 11/11 PASS + Suite completa 113/113 PASS)

| Caso | Módulo(s) | Hipótesis | Resultado Post-Lote 2 | Evidencia / Hallazgo |
|---|---|---|---|---|
| **`TC-F3-01`** | `M06`, `M07` | `HIP-01` | **`PASS`** | **`QA-016` (`RESUELTO`):** Sencillo `S/ 100.00` de `CAJA-01` transiciona a `PENDING_HANDOVER` y `waiterCashAdjustment == 0.00` tras `receive`. |
| **`TC-F3-02`** | `M03`, `M04`, `M06` | `HIP-02` | **`PASS`** | **`QA-017` (`RESUELTO`):** `hay-turno-abierto` excluye `CAJA-DIGITAL` (`false`); en modelo mixto solo autoriza al mozo con turno propio `OPEN`. |
| **`TC-F3-03 (POS)`** | `M05`, `M10` | `HIP-03b` | **`PASS`** | **`QA-018` (`RESUELTO`):** Venta 100 % crédito de reserva (`totalVenta=0.00`, `pagos=[]`) se anula en su turno abierto (`200 OK`), restaura `creditUsed=0.00` y bloquea doble anulación (`409`). |
| **`TC-F3-04`** | `M05`, `M06` | `HIP-04` | **`PASS`** | **`QA-019` (`RESUELTO`):** Venta de `CAJA-DIGITAL` de hace 15 días bloqueada al intentar anular (`409 Conflict`). |
| **`TC-F3-05 / 05b`** | `M09`, `M10` | `HIP-05` | **`PASS`** | Validado flujo de emisión de entradas vs. check-in de reserva pagada (`11/11 PASS`). |
| **`TC-F3-06`** | `M03`, `M08` | `HIP-09a` | **`PASS`** | **`QA-020` (`RESUELTO`):** Anular ítem `ENTREGADO` no repone stock (`initialStock - 1` conservado). |
| **`TC-F3-06b / 10`** | `M02`, `M03`, `M08` | `HIP-09` | **`PASS`** | Creación de pedido con receta (`preparadoPorReceta=true`) descuenta insumos correctamente. |
| **`TC-F3-07`** | `M08`, `M11` | `HIP-09f` | **`PASS`** | **`QA-021` (`RESUELTO`):** `stockActual == stockMinimo` incluido de forma uniforme en `/stock-bajo` y `/reports/inventory`. |
| **`TC-F3-09`** | `M05`, `M06`, `M11` | — | **`PASS`** | Boleta `S/ 700.00` sin DNI rechazada (`400`); con DNI + pago mixto (`EFECTIVO 300` + `YAPE 400`) cuadra `subtotal + igv == total`, `TurnoCaja` y genera `.xlsx` (`PK`) y `.pdf` (`%PDF-`) válidos. |
| **`TC-F3-11E`** | `M07`, `M12` | *Nuevo* | **`PASS`** | **`QA-022` (`RESUELTO`):** Con `waiterPersonalShiftEnabled=false`, `POST /api/v1/waiter-shifts/open` devuelve `409 Conflict`. |

### B. Regresión de Suites Existentes

- Todas las 18 clases de prueba backend pasaron: **`113/113 PASS`** (`0` fallos, `0` errores, `0` omitidas).
- Pruebas actualizadas explícitamente por cambio de regla aprobada:
  - `PedidoPreparationTest.legacyProductsStillRequirePreparation` (`QA-001` aprobado).
  - `JaranaBarFlujoE2ETest.testCicloEntregadoYEstaciones` (`D2 / QA-017` aprobado).

### C. Frontend (`TC-F3-12` — 16 archivos / 71 tests PASS, estado `PARCIAL`)

- [auth.service.spec.ts](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/src/app/services/auth.service.spec.ts) (`2` PASS), [secure-image.service.spec.ts](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/src/app/services/secure-image.service.spec.ts) (`2` PASS), [cash-denomination-counter.spec.ts](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/src/app/components/cash-denomination-counter/cash-denomination-counter.spec.ts) (`1` PASS), [kiosk-ticket-pdf.spec.ts](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/src/app/pages/kiosk/kiosk-ticket-pdf.spec.ts) (`2` PASS), junto con las 12 specs vigentes restantes (`71/71 PASS`).

---

## 3. Trazabilidad Individual de Casos Planificados de Fase 3

| Caso | Descripción | Estado Individual | Evidencia / Destino |
|---|---|---|---|
| `TC-F3-01` | Entrega de sencillo (`QA-016`) | `APROBADO` | [QaPhase3BusinessInvariantsTest.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/test/java/com/percy/cursos/integration/QaPhase3BusinessInvariantsTest.java) (`tcF301`) |
| `TC-F3-02` | `anyShiftOpen()` vs `CAJA-DIGITAL` (`QA-017`) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF302`) |
| `TC-F3-03 (POS)` | Anulación venta 100 % crédito POS (`QA-018`) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF303`) |
| `TC-F3-03a` | Pedido QR Digital cubierto 100 % con crédito | `NO_EJECUTADO` | Diferido; no declarado aprobado |
| `TC-F3-04` | Anulación retroactiva `CAJA-DIGITAL` 15d (`QA-019`) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF304`) |
| `TC-F3-05 / 05b` | Aforo evento vs reserva confirmada (`HIP-05`) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF305`, `tcF305b`) |
| `TC-F3-06 (anular)` | Anular ítem `ENTREGADO` sin reponer stock (`QA-020`) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF306`) |
| `TC-F3-06b` | `recogerListosPorMesa` sync explícito `Pedido.estado` | `NO_EJECUTADO` | Diferido; `tcF306b` cubrió solo descuento de receta (`TC-F3-10`) |
| `TC-F3-07 (stockBajo)` | Paridad `<= stockMinimo` (`QA-021`) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF307`) |
| `TC-F3-07c/d/e` | `requiresApproval + DEPOSIT`, cancelación + re-reserva mismo teléfono, cierre `CAJA-PUERTA` con mesas | `NO_EJECUTADO` | Diferido (parcialmente cubierto por `ReservationsAndDoorIntegrationTest` y `MultiCashRegisterIntegrationTest`, sin caso individual QA-F3) |
| `TC-F3-08` | Reloj JVM `TZ=UTC` vs `America/Lima` (`HIP-10`) | `NO_EJECUTADO` | Trasladado / pendiente de ejecución dedicada |
| `TC-F3-09` | Reconciliación Boleta >=700, mixto, IGV, XLSX/PDF | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF309`) |
| `TC-F3-10` | Recetas e insumos compartidos (descuento al crear) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF306b_tcF310`) |
| `TC-F3-11A..D` | Paridad JSON/XLSX/PDF en los 6 reportes (`cash`, `waiter-cash`, `sales`, `staff`, `admissions`, `inventory`) | `NO_EJECUTADO` | Solo `sales.xlsx` y `sales.pdf` en `tcF309`; resto diferido |
| `TC-F3-11E` | Bloqueo `waiterPersonalShiftEnabled=false` (`QA-022`) | `APROBADO` | `QaPhase3BusinessInvariantsTest` (`tcF311`) |
| `TC-F3-12` | Suite Vitest frontend (`16` archivos / `71` tests) | `PARCIAL` | Excluye `barra.spec.ts` y `caja.spec.ts` (`QA-002` abierto) |
