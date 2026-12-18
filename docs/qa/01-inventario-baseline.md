# Inventario Técnico Baseline — JaranaBar (BAR-v4)

> **Propósito (Optimización de tokens):** Inventario congelado del repositorio en commit `41fae18`. No releer archivos ya inventariados salvo que cambien tras una remediación autorizada.

## 1. Stack y Estructura Inventariada

- **Backend (`backend/`):** Java 21, Spring Boot `4.1.1`, Maven, Spring Web MVC, Spring Data JPA, Spring Security (JWT `jjwt 0.12.6`), Jakarta Bean Validation, Flyway (`flyway-database-postgresql`), Apache POI `6.0.0`, OpenPDF `3.0.5`, `@EnableScheduling`. 32 controladores REST, 29 entidades JPA + 2 tablas de unión (`receta_insumos`, `reservation_tables`).
- **Frontend (`frontend/`):** Angular `22.0.0` (standalone + signals + `@angular/forms/signals`), TypeScript `~6.0.2`, RxJS `~7.8.0`, `@angular/build:application`, `qrcode ^1.5.4`, Vitest `^5.0.4` + jsdom `^30.1.2`, Prettier `^3.8.1`. 21 vistas/rutas, 23 servicios. `tsconfig.json` sin `strict: true` ni `strictTemplates: true`.
- **Base de datos:** PostgreSQL `16-alpine`, `V1__baseline.sql` (2,150 líneas) + runners Java (`PostgresWaiterShiftMigration`, `ReservationSchemaUpdater`, `LegacyPinMigration`, `DataInitializer`, `CashRegisterBootstrapService`).
- **Infraestructura:** `docker-compose.yml` (`bar-database`, `bar-backend`, `bar-frontend` con Nginx `1.27-alpine`). Sin `.github/workflows`.
- **Operación:** `scripts/apertura.ps1`, `scripts/apertura.sql` (22 mesas en Pista/VIP/Box VIP), `scripts/limpiar-demo.ps1`.
- **Pruebas existentes:**
  - Backend: 17 clases / **`102` `@Test` reales** (`49` en 7 clases `@SpringBootTest` contra Postgres `jaranabar_test:9182` + `53` unitarias Mockito en 10 clases; Surefire ejecutó `102/102`, `0` omitidos).
  - Frontend: 14 archivos `*.spec.ts` (`72` tests en Vitest).

## 2. Métricas Baseline (Fase 0)

| Métrica | Valor Baseline | Fecha | Evidencia |
|---|---|---|---|
| Build y arranque stack QA a `healthy` (`bar-v4-qa`) | `24.5 s` (3 servicios `healthy`, caché Docker) | 2026-12-18 | [tc-f0-02-build-up.log](../../qa-artifacts/f0/tc-f0-02-build-up.log) |
| Suite Backend existente (`mvn test`) | `102` tests: `101` passed, `1` failed (`PedidoPreparationTest`), `01:36 min` | 2026-12-18 | [tc-f0-05-backend-tests.log](../../qa-artifacts/f0/tc-f0-05-backend-tests.log) |
| Suite Frontend existente (`ng test`) | `14` archivos (`72` tests): `66` passed, `6` failed (`barra.spec.ts`, `caja.spec.ts`), `4.49 s` | 2026-12-18 | [tc-f0-05-06-frontend.log](../../qa-artifacts/f0/tc-f0-05-06-frontend.log) |
| Bundle inicial Angular (`npm run build`) | `632.12 kB` raw / `152.35 kB` transfer (`7.115 s`); 2 CSS > `12 kB` warn | 2026-12-18 | [tc-f0-06-frontend-budgets.log](../../qa-artifacts/f0/tc-f0-06-frontend-budgets.log) |
