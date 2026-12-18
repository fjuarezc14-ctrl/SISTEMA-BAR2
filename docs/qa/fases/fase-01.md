# Reporte de Fase 1 — Análisis Estático, SAST, SCA, Calidad y Cobertura

- **Rama:** `qa/pre-prod-audit` (sobre commit `41fae18`)
- **Fecha de ejecución:** 2026-12-18
- **Estado de la Fase 1:** `FALLIDA` *(0 secretos reales y 0 vulnerabilidades SAST confirmadas en código propio; falla el criterio de aceptación de 0 CVEs Críticos con fix disponible en dependencias/imágenes Docker, más brechas de formato/higiene y limitación de cobertura Frontend)*

---

## 1. Resultados por Prueba (`TC-F1-01` a `TC-F1-06`)

| Caso | Descripción / Herramienta | Resultado | Métricas / Resumen Real | Evidencia |
|---|---|---|---|---|
| **TC-F1-01** | Escaneo de secretos (`zricethezav/gitleaks` sobre 64 commits) | `PASS` | `2` alertas en archivos de test (`InitialBarDataTest.java:226`, `src/test/resources/application.properties:9`) -> **Falsos positivos / claves exclusivas de test**. `0` secretos reales de producción. | [gitleaks.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/gitleaks.json) |
| **TC-F1-02 (Img)** | SCA sobre imágenes Docker (`aquasec/trivy image`) | `FAIL` | **Backend (`bar-v4-qa-backend:qa`):** `26` CVEs (`4 CRITICAL`, `22 HIGH`) en `tomcat-embed-core 11.0.24`, `jackson-core/databind 2.21.5`/`3.1.5`, `libc6`, `pebble`. **Frontend (`bar-v4-qa-frontend:qa` / Alpine 3.21.3):** `80` CVEs (`3 CRITICAL`, `77 HIGH`) en `brotli-libs`, `libcrypto3`/`libssl3`, `curl`, `busybox`, `libexpat`. | [trivy-img-backend.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/trivy-img-backend.json), [trivy-img-frontend.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/trivy-img-frontend.json) |
| **TC-F1-02/05 (FS)** | SCA (`aquasec/trivy fs`) | `BLOQUEADA` *(PENDIENTE)* | Falló por `429 Too Many Requests` desde `repo.maven.apache.org` al resolver `spring-boot-starter-parent:4.1.1`. Cubierto en artefactos compilados vía `trivy image`. | [trivy-misconfig.err](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/trivy-misconfig.err) |
| **TC-F1-05 (IaC)** | Misconfiguración IaC (`aquasec/trivy config`) | `FAIL` | `2` hallazgos `HIGH` (`DS-0002`: `Image user should not be 'root'` en `frontend/Dockerfile` y `frontend/Dockerfile.multistage`). `backend/Dockerfile` y `docker-compose.yml` sin alertas `MEDIUM+`. | [trivy-config-iac.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/trivy-config-iac.json) |
| **TC-F1-03** | SAST Java + TS + OWASP (`semgrep/semgrep` + `SpotBugs 4.8.6.6`) + Cobertura (`JaCoCo 0.8.12`) | `PASS` *(con riesgos menores)* | **Semgrep:** `3` resultados (`1` falso positivo en `ReportQueries.java:101`, `2` warnings reales en `nginx.conf:33,39`). **SpotBugs:** `261` alertas (`251` ruido `EI_EXPOSE_REP*` en DTOs/DI; `10` no triviales, incl. `2` `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` en `FileStorageService`). **JaCoCo Backend:** `80.9 %` líneas, `60.3 %` ramas, `78.0 %` instrucciones. | [semgrep.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/semgrep.json), [spotbugs.xml](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/spotbugs.xml), [jacoco-backend.csv](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/jacoco-backend.csv) |
| **TC-F1-04** | Tipado, formato y cobertura Frontend (`tsc`, `prettier`, `ng test --coverage`) | `PARCIAL` | `tsc --noEmit`: `0` errores. `tsc -p tsconfig.app.json --noEmit --strict`: **`0` errores** (el código ya es compatible con `strict: true`). `prettier --check`: **`163` archivos** con diferencias de formato. Cobertura Vitest: **bloqueada** (falta `@vitest/coverage-v8` / `istanbul` en `package.json`). | [fe-tsc-strict.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/fe-tsc-strict.log), [fe-prettier.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/fe-prettier.log), [fe-coverage.log](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/fe-coverage.log) |
| **TC-F1-06** | Auditoría determinista `constitution.md` (`audit-constitution.ps1`) | `PASS` *(con observaciones)* | `0` `catch` vacíos en Java (`1` bloque en `auth.service.ts` con `catch {}` silencioso en `localStorage`); `0` `System.out`/`printStackTrace`; `0` APIs DOM inseguras (`innerHTML`, `eval`); `0` `Double/Float` en DTOs/modelos; `2` llamadas `/api/v1` hardcodeadas en `business-profile.service.ts:39,47` (`HIP-12`). | [constitution-audit.txt](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/qa-artifacts/f1/constitution-audit.txt) |

---

## 2. Cobertura Backend Alcanzada (JaCoCo 0.8.12 Baseline)

- **Global Backend:** **Líneas `80.9 %` (`5,770 / 7,133`)** · **Ramas `60.3 %` (`1,792 / 2,974`)** · **Instrucciones `78.0 %` (`29,419 / 37,698`)**

| Paquete (`com.percy.cursos.*`) | Líneas cubiertas | Ramas cubiertas |
|---|---|---|
| `config` | `294 / 297` (`99.0 %`) | `89 / 104` (`85.6 %`) |
| `controller` | `490 / 694` (`70.6 %`) | `66 / 126` (`52.4 %`) |
| `dto` | `284 / 380` (`74.7 %`) | `10 / 12` (`83.3 %`) |
| `exception` | `59 / 83` (`71.1 %`) | `4 / 8` (`50.0 %`) |
| `model` | `1,189 / 1,417` (`83.9 %`) | `214 / 368` (`58.2 %`) |
| `repository` | `20 / 20` (`100.0 %`) | `4 / 4` (`100.0 %`) |
| `security` | `78 / 89` (`87.6 %`) | `22 / 32` (`68.8 %`) |
| `service` | `3,182 / 3,954` (`80.5 %`) | `1,297 / 2,208` (`58.7 %`) |
| `service.comprobante` | `40 / 41` (`97.6 %`) | `28 / 34` (`82.4 %`) |
| `service.storage` | `103 / 125` (`82.4 %`) | `42 / 56` (`75.0 %`) |
| `util` | `30 / 30` (`100.0 %`) | `16 / 22` (`72.7 %`) |

---

## 3. Triaje Deduplicado de Hallazgos (Nuevos + Confirmados vs. Falsos Positivos)

### A. Defectos Confirmados y Riesgos Potenciales Nuevos

| ID | Clasificación | Severidad | Descripción con evidencia |
|---|---|---|---|
| **`QA-004`** *(NUEVO)* | **Defecto confirmado (SCA)** | **`S1` (Crítica)** | **4 CVEs `CRITICAL` en `tomcat-embed-core 11.0.24`** (`CVE-2026-65182` bypass `web.xml`, `CVE-2026-65637` HTTP/2 SNI, `CVE-2026-65905` DIGEST replay, `CVE-2026-68525` FORM bypass; fix en `11.0.25`) + 22 `HIGH`. *Aplicabilidad:* baja/no explotable directamente en JaranaBar (JWT Bearer stateless HTTP/1.1 sin `web.xml`/DIGEST/FORM). *Estrategia compatible (sin implementar):* subir `spring-boot-starter-parent` al parche `4.1.x` con Tomcat `>= 11.0.25` y Jackson `>= 2.21.7`/`3.1.7` (o `<tomcat.version>11.0.25</tomcat.version>`). |
| **`QA-005`** *(NUEVO)* | **Defecto confirmado (SCA)** | **`S1` (Crítica)** | **3 CVEs `CRITICAL` + 77 `HIGH` en `nginx:1.27-alpine` (`Alpine 3.21.3`)**: `CVE-2026-111497` (`brotli-libs 1.1.0-r2` -> `1.1.1-r0`/`>=1.2.1-r0`, OOB write) y `CVE-2026-31789` (`libcrypto3`/`libssl3 3.3.3-r0` -> `3.3.7-r0`, **solo 32-bit**, no aplica en `amd64`/`arm64`). *Estrategia compatible (sin implementar):* migrar `frontend/Dockerfile*` a `nginx:1.28-alpine` (o `nginx:stable-alpine` con `apk upgrade --no-cache`). |
| **`QA-010`** *(NUEVO)* | **Defecto confirmado (IaC)** | **`S2` (Media)** | **Contenedor Frontend corre como `root`** (`DS-0002` `HIGH` en `frontend/Dockerfile` y `frontend/Dockerfile.multistage`). Recomendado usar `nginxinc/nginx-unprivileged` o ajustar usuario no-root. |
| **`QA-006`** *(NUEVO)* | **Riesgo potencial** | **`S2` (Media)** | **Nginx reenvía `$http_host` sin validar (`nginx.conf:33,39`):** Detectado por Semgrep (`request-host-used`), permite Host Header Injection hacia `bar-backend` si el proxy externo no filtra el encabezado `Host`. |
| **`QA-007`** *(NUEVO)* | **Riesgo potencial** | **`S3` (Baja)** | **SpotBugs `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` en `FileStorageService.java:80,168` (`store`, `resolveSafely`):** Posible NPE en `Path.getParent()` si la ruta base fuera relativa de un segmento; requiere revisión defensiva. |
| **`QA-008`** *(Confirma `HIP-12`)* | **Defecto confirmado** | **`S2` (Media)** | **URLs `/api/v1` hardcodeadas en `business-profile.service.ts:39,47`** (y previamente detectadas en `app.ts:73`, `settings.ts:161,198` — omiten `environment.apiUrl` y `authInterceptor` en `development`). |
| **`QA-009`** *(NUEVO)* | **Defecto confirmado (Higiene)** | **`S3` (Baja)** | **`163` archivos Frontend fuera de formato Prettier** (`npx prettier --check`) y **`catch {}` silenciosos en `auth.service.ts:125,138`** al manipular `localStorage`. |

### B. Falsos Positivos Descartados (No generan defecto)

1. **Semgrep `formatted-sql-string` en `ReportQueries.java:101`:** Falso positivo — `query` y `registerFilter` son literales JPQL estáticos internos con parámetros enlazados vía `.setParameter(...)` (sin input de usuario).
2. **Gitleaks (2 alertas en `InitialBarDataTest.java:226` y `src/test/resources/application.properties:9`):** Falsos positivos respecto a secretos de producción (son claves sintéticas exclusivas de pruebas).
3. **SpotBugs `EI_EXPOSE_REP` / `EI_EXPOSE_REP2` (`251` alertas) y `URF_UNREAD_FIELD` (`3` en `CashAuditEvent.java`):** Ruido estructural de análisis estático sobre inyección de beans Spring, DTOs y columnas JPA de auditoría.

---

## 4. Limitaciones de la Fase 1

- **Cobertura Vitest Frontend:** No pudo medirse porque `@vitest/coverage-v8` (o `istanbul`) no está instalado en `frontend/package.json` (se respeta no modificar `package.json`).
- **Trivy FS (`vuln`/`misconfig`):** Bloqueado por HTTP `429 Too Many Requests` de `repo.maven.apache.org`; la evaluación SCA quedó cubierta mediante `trivy image` sobre los artefactos compilados reales (`bar-v4-qa-backend:qa` y `bar-v4-qa-frontend:qa`).
