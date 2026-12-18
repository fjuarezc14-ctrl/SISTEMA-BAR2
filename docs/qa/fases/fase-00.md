# Reporte de Fase 0 — Entorno Aislado de QA, Baseline y Verificación de Build/Arranque

- **Rama:** `qa/pre-prod-audit` (sobre commit `41fae18`)
- **Fecha de ejecución:** 2026-12-18
- **Estado de la Fase 0:** `FALLIDA` *(entorno QA aislado operativo y perfil `prod` validado; falla el criterio de tasa de pase 100% en la suite baseline existente)*

---

## 1. Verificación de Aislamiento del Entorno QA

- **Guardrail ejecutado:** [guard-qa-env.ps1](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa/scripts/guard-qa-env.ps1) -> `GUARD_QA_OK` (proyecto `bar-v4-qa`, puertos `19180-19182`, volúmenes `*_qa`, red `bar-v4-qa-net`).
- **Snapshot Docker previo vs. posterior:** Los contenedores activos del desarrollador (`bar-database`, `bar-backend`, `bar-frontend`), sus volúmenes (`bar_v4_postgres_data`, `bar_v4_uploads`) y red (`bar-v4-net`) permanecieron `Up (healthy)` sin alteración antes, durante y después de la Fase 0.
- **Limpieza:** `docker compose -p bar-v4-qa -f qa/docker-compose.qa.yml down -v` ejecutado al cierre (se conservan únicamente los volúmenes de caché de dependencias `bar_v4_qa_m2_cache` y `bar_v4_qa_npm_cache` para acelerar Fases 1–3).

---

## 2. Resultados Reales de Casos de Prueba

| Caso | Descripción | Resultado | Métrica / Evidencia real | Archivo de evidencia |
|---|---|---|---|---|
| **TC-F0-01** | Validación sintáctica `qa/docker-compose.qa.yml` y `docker-compose.yml` | `PASS` | `config --quiet` exitoso (`RC=0` en ambos). | [tc-f0-01-compose-config.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-01-compose-config.log) |
| **TC-F0-02** | Build multi-stage y arranque `healthy` del stack `bar-v4-qa` | `PASS` | Arranque completo a `healthy` en `24.5 s`; `GET /` = `200`, `GET /api/v1/categorias` = `200` (`623` bytes). | [tc-f0-02-build-up.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-02-build-up.log) |
| **TC-F0-03** | Fail-fast en perfil `prod` (sin `JWT_SECRET` / sin `DB_PASSWORD` / BD vacía sin `APP_ADMIN_PASSWORD`) | `PASS` | Caso A sin `JWT_SECRET`: `RC=1` (`PlaceholderResolutionException: Could not resolve placeholder 'JWT_SECRET'`); Caso B sin `APP_ADMIN_PASSWORD`: `RC=1` (`IllegalStateException: Defina APP_ADMIN_PASSWORD...`); Caso C sin `SPRING_DATASOURCE_PASSWORD`: `RC=1` (fallo de arranque en datasource/EntityManager). | [tc-f0-03-caso-a-extract.txt](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-03-caso-a-extract.txt), [tc-f0-03-caso-b.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-03-caso-b.log), [tc-f0-03-caso-c-dbpass.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-03-caso-c-dbpass.log) |
| **TC-F0-04** | Aislamiento `prod` con `APP_SEED_DEMO=true` y endpoints `dev` | `PASS` | BD creada solo con `admin:ROLE_ADMIN` (0 cuentas demo); anónimo `401`; autenticado como `ROLE_ADMIN`: `GET /api/v1/dev/reset-enabled` = `404`, `POST /api/v1/dev/reset-operations` = `404`. | [tc-f0-04-prod-isolation.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-04-prod-isolation.log), [tc-f0-04-admin-check.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-04-admin-check.log) |
| **TC-F0-05 (BE)** | Suite baseline Backend (`mvn test` contra Postgres 16 QA) | `FAIL` | `102` tests ejecutados en `01:36 min`: `101 passed`, **`1 failed`** (`PedidoPreparationTest.legacyProductsStillRequirePreparation:31`), `0 errors`, `0 skipped`. | [tc-f0-05-backend-tests.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-05-backend-tests.log) |
| **TC-F0-05 (FE)** | Suite baseline Frontend (`ng test --watch=false` Vitest) | `FAIL` | `14` archivos / `72` tests en `4.49 s`: `12` archivos passed, **`2 failed`** (`66 passed`, **`6 failed`**: `barra.spec.ts` [1], `caja.spec.ts` [5]). | [tc-f0-05-06-frontend.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-05-06-frontend.log) |
| **TC-F0-06** | Build de producción Angular y presupuestos de bundles | `PASS` *(con warnings)* | Build `RC=0` (`7.115 s`). Initial total: `632.12 kB` raw / `152.35 kB` transfer (`<= 700 kB`). Warnings `anyComponentStyle`: `reserve.css` (`13.03 kB`), `door.css` (`12.21 kB`) > `12.00 kB`; CommonJS bailout en `qrcode` y `dijkstrajs`. | [tc-f0-06-frontend-budgets.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f0/tc-f0-06-frontend-budgets.log) |

---

## 3. Verificaciones Puntuales y Clasificación Preliminar de los 7 Fallos

- **Explicación 108 vs. 102 pruebas Backend:** El inventario estático inicial sobreestimó el total (`39 + 69 = 108`). El conteo real de `@Test` en las 17 clases es exactamente **`102`** (`49` en 7 clases `@SpringBootTest` + `53` en 10 clases unitarias). Surefire ejecutó `102/102` (`0` omitidos).
- **Clasificación preliminar y reevaluación de severidad:**
  1. **`QA-001` (`PedidoPreparationTest.legacyProductsStillRequirePreparation:31`, 1 fallo):** *Prueba desactualizada vs. regla `[PENDIENTE_VALIDACION_HUMANA]`* — `PedidoService.cambiarEstadoPreparacion:229-230` permite transición `PENDIENTE -> LISTO` directamente; el test antiguo esperaba `ConflictException`. Severidad reevaluada a **`S3` (Baja)** si el atajo de barra es intencional (o `S2` si debe exigir `EN_PREPARACION`).
  2. **`QA-002a` (`barra.spec.ts:33`, 1 fallo):** *Prueba desactualizada por cambio de UI/copy* — `barra.html:130` muestra `' ✓ Listo para llevar '` en lugar de `'Iniciar'`. Sin impacto funcional en producción; severidad reevaluada a **`S3` (Baja)**.
  3. **`QA-002b` (`caja.spec.ts:65`, 5 fallos):** *Prueba desactualizada por refactor de template* — `caja.spec.ts` busca la clase `.caja-fisica` que ya no existe en `caja.html` (los botones `Abrir turno de caja` / `Cerrar turno` sí existen en líneas 37–43). Sin impacto funcional confirmado (a verificar en E2E Fase 6); severidad reevaluada a **`S3` (Baja)**.

## 4. Problemas Encontrados y Limitaciones

1. **`QA-001` (`S3` — Baja, `[PENDIENTE_VALIDACION_HUMANA]`):** `PedidoPreparationTest.legacyProductsStillRequirePreparation:31`.
2. **`QA-002` (`S3` — Baja):** 6 fallos en tests Vitest desactualizados (`barra.spec.ts` y `caja.spec.ts`).
3. **`QA-003` (`S3` — Baja): Warnings de build Angular (`reserve.css`, `door.css` > `12 kB` warn y CommonJS `qrcode`/`dijkstrajs`).**
4. **Bloqueos / Limitaciones:** Ningún bloqueo de entorno en Fase 0. La suite existente en `main` presenta 7 fallos de tests unitarios desactualizados, manteniendo la Fase 0 en estado `FALLIDA` hasta el punto de control de remediación.
