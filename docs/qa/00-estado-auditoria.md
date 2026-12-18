# Checkpoint Maestro de Auditoría SQA — JaranaBar (BAR-v4)

- **Rama de auditoría:** `qa/pre-prod-audit`
- **Commit base:** `41fae18`
- **Modalidad:** B (Puntos de control y remediación focalizada previa autorización)
- **Última actualización:** 2026-12-18 (tras Lote 2 de Remediación Controlada)

## Estado de las Fases

| Fase | Nombre | Estado | Fecha / Hora | Resumen breve | Reporte |
|---|---|---|---|---|---|
| **Fase 0** | Entorno Aislado de QA, Baseline y Arranque | `PARCIAL` | 2026-12-18 | Entorno QA y `prod` verificados (`DevReset` 404). `QA-001` resuelto en Lote 2 (BE 113/113 PASS); persiste `QA-002` (6 fallos FE en `barra.spec.ts` / `caja.spec.ts`). | [fase-00.md](fases/fase-00.md) |
| **Fase 1** | Análisis Estático, SAST y SCA | `PARCIAL` | 2026-12-18 | Lote 1: `QA-010` y desbloqueos F1 resueltos; `QA-004` (`0 CRIT`), `QA-005` (`6 CRIT` `nginx` upstream), `QA-006`..`QA-009` abiertos. | [fase-01.md](fases/fase-01.md) |
| **Fase 2** | BD, Flyway, Índices e Integridad | `PARCIAL` | 2026-12-18 | Lote 1: `QA-011`, `QA-012`, `QA-013`, `QA-015` resueltos; **`QA-014` en `PARCIAL`** (`/barra/fifo` en `27 SQL` vs `<= 4`). | [fase-02.md](fases/fase-02.md) |
| **Fase 3** | Unitarias, Integración y Reglas de Negocio | `PARCIAL` | 2026-12-18 | **Lote 2 ejecutado:** `QA-016`..`QA-022` y `QA-001` resueltos; **BE `113/113 PASS`** (JaCoCo `82.74 %`); **FE `PARCIAL`** (`71/71`, excl. `QA-002`); casos `TC-F3-03a/06b/07c-e/08/11A-D` sin evidencia individual. | [fase-03.md](fases/fase-03.md) · [remediacion-lote-02.md](remediacion-lote-02.md) |
| **Fase 4** | Concurrencia y Casos Extremos | `FALLIDA` | 2026-12-18 | Suite `QaPhase4ConcurrencyAndEdgeCasesTest` contra PostgreSQL 16 QA: **`0` deadlocks `40P01`**, **`0` `500`**; **2 defectos confirmados (`QA-023` contención 9/10 cobros `@Version`, `QA-024` carrera `closeSession` vs `placeOrderBySession`)**; `TC-F4-05` pendiente por fixture `CAJA-PUERTA`. | [fase-04.md](fases/fase-04.md) |
| **Fase 5** | Seguridad OWASP ASVS / Top 10 / DAST | `NO_EVALUADA` | — | — | — |
| **Fase 6** | E2E Flujos Críticos, Documentos y Regresión | `NO_EVALUADA` | — | — | — |
| **Fase 7** | Accesibilidad WCAG 2.2 AA, UX y Visual | `NO_EVALUADA` | — | — | — |
| **Fase 8** | Carga, Resiliencia, Prod-Readiness y Go/No-Go | `NO_EVALUADA` | — | — | — |

## Parámetros Provisionales y Pendientes de Confirmación

- **Capacidad provisional:** 22 mesas (`apertura.sql`), 40–60 clientes concurrentes, 12 operadores de staff (valores provisionales, no definitivos).
- **Dispositivos objetivo:** Android, iPhone, tablets, equipos de escritorio y pantallas TV/KDS.
- **Infraestructura definitiva de producción y proxy HTTPS:** `PENDIENTE_CONFIRMACION`.

## Próximo Paso

Revisar los resultados del **Lote 2** en [remediacion-lote-02.md](remediacion-lote-02.md) y el cierre de la **Fase 3** en [fase-03.md](fases/fase-03.md). Autorizar el inicio de la **Fase 4 (Concurrencia y Casos Extremos)**.
