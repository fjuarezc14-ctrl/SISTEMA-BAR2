# Plan Maestro Integral de Aseguramiento de Calidad (SQA) — JaranaBar (BAR-v4)

**Organización:** VT VALETEC — Equipo Multidisciplinario Senior (SQA, Arquitectura, Testing, Ciberseguridad, Análisis de Negocio, UI/UX y DevSecOps)  
**Sistema bajo evaluación:** JaranaBar (`BAR-v4` / operación *TAITA DISCO*)  
**Línea base de repositorio inspeccionada:** Rama `main`, commit `41fae18` (2026-12-18)  
**Estado actual de evaluación:** `EN_EJECUCION (Fase 0)` — Modalidad B aprobada (puntos de control y remediación focalizada previa autorización)  
**Rama de auditoría:** `qa/pre-prod-audit` (sobre commit `41fae18`, sin modificaciones a código funcional ni commits)  
**Referencias normativas (vigencia verificada 2026):** ISO/IEC 25010:2023 (vigente) · ISO/IEC 25023:2016 / serie ISO/IEC 2502n (métricas) · ISO/IEC/IEEE 29119 (ediciones 2021–2022) · OWASP ASVS 4.0.3 (con seguimiento de ASVS 5.0) · OWASP Top 10:2021 (con seguimiento de evolución 2025) · WCAG 2.2 AA (W3C Rec. 2023) · [constitution.md](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/constitution.md)

> [!IMPORTANT]
> **Principio rector de evidencia:** Durante esta etapa de planificación no se ha modificado código, instalado herramientas ni ejecutado pruebas. Todas las anomalías listadas en la Sección 1 son **hallazgos preliminares de inspección estática (hipótesis prioritarias)** que deberán confirmarse o refutarse con evidencia reproducible durante la ejecución. Ninguna funcionalidad se considerará `APROBADA` sin evidencia ejecutable trazable.

---

## 1. Diagnóstico Real del Repositorio (Basado en Evidencia)

### 1.1 Arquitectura, Stack Tecnológico e Infraestructura

| Capa | Evidencia real del repositorio | Archivo de referencia |
|---|---|---|
| **Backend** | Java 21, Spring Boot `4.1.1` (Maven), Spring Web MVC, Spring Data JPA, Spring Security (JWT stateless con `jjwt 0.12.6`), Jakarta Bean Validation, Flyway (`flyway-database-postgresql`), Apache POI `6.0.0` (`.xlsx`), OpenPDF `3.0.5` (`.pdf`), `@EnableScheduling`. Sin Actuator, sin plugins SAST/SCA/JaCoCo. | [pom.xml](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/pom.xml) |
| **Frontend** | Angular `22.0.0` (standalone + signals + `@angular/forms/signals`), TypeScript `~6.0.2`, RxJS `~7.8.0`, `@angular/build:application`. Única dependencia runtime de terceros: `qrcode ^1.5.4` (sin UI kit externo; CSS propio *"Warm Gastro-Editorial"* con tema claro/oscuro). Sin ESLint ni E2E; `tsconfig.json` sin `strict: true` ni `strictTemplates: true`. | [package.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/package.json), [tsconfig.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/tsconfig.json), [styles.css](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/src/styles.css) |
| **Base de Datos** | PostgreSQL `16-alpine`. **31 tablas** (29 entidades JPA + `receta_insumos` + `reservation_tables`). Todos los montos usan `BigDecimal` (`numeric(10,2)` / `(12,2)`). Flyway `V1__baseline.sql` (2,150 líneas) activo solo en `prod`; además corren 3 migradores/actualizadores Java al arranque (`PostgresWaiterShiftMigration`, `ReservationSchemaUpdater`, `LegacyPinMigration`). Solo 3 índices explícitos no-PK/UK en todo el esquema (todos en `reservations`). | [V1__baseline.sql](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/resources/db/migration/V1__baseline.sql), [ReservationSchemaUpdater.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/config/ReservationSchemaUpdater.java) |
| **Infraestructura y Docker** | 3 servicios en Docker Compose: `bar-database` (`127.0.0.1:9182`), `bar-backend` (`127.0.0.1:9180`, usuario no-root `appuser`, JVM `MaxRAMPercentage=75.0`, healthcheck contra `/api/v1/categorias`), `bar-frontend` (Nginx `1.27-alpine`, puerto `9181`, proxy `/api/` -> `bar-backend:8080`, `client_max_body_size 5M`). Volúmenes persistentes: `bar_v4_postgres_data` y `bar_v4_uploads`. Sin límites de CPU/RAM en Compose. Sin `.github/workflows`. | [docker-compose.yml](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/docker-compose.yml), [Dockerfile](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/Dockerfile), [nginx.conf](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/nginx.conf) |
| **Operación y Scripts** | Scripts de puesta en marcha y limpieza: `apertura.ps1` + `apertura.sql` (respaldo SHA-256 + truncado selectivo + carga de 22 mesas en 3 zonas, carta de productos, insumos de barra por dosis de 5 ml / 100 g y fórmulas en `receta_insumos`) y `limpiar-demo.ps1`. | [apertura.ps1](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/scripts/apertura.ps1), [apertura.sql](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/scripts/apertura.sql), [limpiar-demo.ps1](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/scripts/limpiar-demo.ps1) |
| **Pruebas Existentes** | **Backend:** 17 clases / 108 `@Test` (7 `@SpringBootTest` = 39 pruebas contra PostgreSQL local `jaranabar_test:9182`, sin H2 ni Testcontainers, con Flyway apagado; 10 unitarias Mockito = 69 pruebas). **Frontend:** 14 archivos `*.spec.ts` en Vitest `5.0.4` + jsdom (sin tests en `login`, `kiosk`, `mesas`, `comandas`, `dashboard`, `reports`, `usuarios`, `waiter-shift`, `caja-comprobantes`, `caja-turnos`, `cash-consolidated`, `event-landing`). **E2E / Carga / A11y / SAST / DAST:** 0. | [application.properties (test)](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/test/resources/application.properties), [angular.json](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/frontend/angular.json) |
| **Entorno Local Detectado** | Docker `29.10.2` disponible en host; `java`, `node`, `npm`, `k6` no están en el PATH del shell estándar. **Implicación directa:** toda la ejecución de pruebas debe estar contenerizada/reproducible sobre Docker (portabilidad 1:1 a GitHub Actions). | Verificación de entorno local |

### 1.2 Mapa de Módulos Funcionales y Roles

- **Roles del sistema (5):** `ROLE_ADMIN`, `ROLE_MESERO`, `ROLE_BARTENDER`, `ROLE_HOST` y rol legado `ROLE_CAJERO` (bloqueado para nuevas asignaciones en [UsuarioService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/UsuarioService.java)).
- **12 Dominios funcionales (32 controladores REST, 23 servicios Angular, 21 vistas/rutas):**
  1. **M01 Autenticación, Usuarios y Roles** (`AuthController`, `UsuarioController`, `RolController` · `/login`, `/usuarios/:seccion`).
  2. **M02 Mesas y Sesiones de Mesa** (`MesaController`, `TableSessionController` · `/mesas`, `/servicio`).
  3. **M03 Pedidos, Comandas y KDS Barra/Cocina** (`PedidoController` · `/caja/pedidos`, `/barra`, `/servicio`).
  4. **M04 Kiosco QR Público y Pagos QR** (`PublicKioskController`, `QrOrderController` · `/m/:token`, `/kiosk/s/:token`, `QrOrdersPanel`).
  5. **M05 POS, Ventas y Comprobantes** (`VentaController`, `ComprobanteFactory`, `ReceiptSeriesCounterService` · `/caja`, `/caja/comprobantes`).
  6. **M06 Multicaja y Turnos de Caja** (`CajaController`, `CashRegisterController`, `ShiftAutoCloseService` · `/caja`, `/caja/turnos`, `/caja/consolidated`).
  7. **M07 Turnos Personales de Mozo y Rendiciones** (`WaiterShiftController`, `WaiterShiftService`, `WaiterHandoverService` · `/caja/mi-turno`).
  8. **M08 Inventario, Recetas/Insumos, Compras, Mermas y Proveedores** (`ProductoController`, `CategoriaController`, `CompraController`, `ProveedorController` · `/inventario/:seccion`).
  9. **M09 Eventos, Tarifas y Control de Puerta / Entradas** (`BarEventController`, `PublicEventController`, `DoorControlController` · `/evento/:id`, `/puerta`).
  10. **M10 Reservas Públicas, Adelantos y Webhooks** (`PublicReservationController`, `ReservationConfigController`, `PaymentWebhookController`, `PaymentMethodSettingController`, `PublicPaymentMethodController` · `/reservar`, `/settings/reservations`).
  11. **M11 Reportes, Exportaciones (XLSX/PDF) y Auditoría** (`ReportController`, `ReportExportController`, `AuditoriaController`, `CashAuditEventController` · `/dashboard`, `/reportes`, `/usuarios/auditoria`, `/usuarios/anulaciones`).
  12. **M12 Perfil del Negocio, Archivos Seguros, Configuración e Infraestructura** (`BusinessProfileController`, `StoredFileController`, `DevResetController`, Nginx, Docker, Scripts · `/settings/:section`).

### 1.3 Catálogo Preliminar de Riesgos y Errores Silenciosos Detectados por Inspección Estática

> [!WARNING]
> Los siguientes **14 hallazgos preliminares (HIP-01 a HIP-14)** se detectaron leyendo el código fuente real. Cada uno cuenta con casos de prueba dedicados en el plan para confirmarlos con evidencia ejecutable antes de decidir remediaciones.

| ID | Severidad estimada | Categoría | Descripción concreta y ubicación en código |
|---|---|---|---|
| **HIP-01** | **Crítica** | Error silencioso contable | **Fuga de fondo de cambio (`openingFloat`) en turnos de mozo:** `WaiterShiftService.giveFloat` descuenta el sencillo de la caja física (`cashierShift.adjustWaiterCash(-amount)`), pero `WaiterShiftClosingService.close` llama a `WaiterShift.finishDirect` que pasa directo a `CLOSED`, saltando `PENDING_HANDOVER` y `WaiterHandoverService.receive`. La caja física queda permanentemente descuadrada en `-openingFloat`. ([WaiterShift.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/model/WaiterShift.java#L104-L112), [WaiterShiftClosingService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/WaiterShiftClosingService.java#L25-L34)) |
| **HIP-02** | **Crítica** | Error silencioso de negocio | **`anyShiftOpen()` permanentemente `true` tras el primer pago QR digital:** `TurnoCajaService.anyShiftOpen()` consulta `findAllOpen()` sin excluir cajas virtuales (`CAJA-DIGITAL`, `COBRO-DIRECTO`). `CAJA-DIGITAL` nunca se cierra ni en el cierre automático de las 06:00 (`ShiftAutoCloseService`), anulando el bloqueo de pedidos con cajas físicas cerradas. ([TurnoCajaService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/TurnoCajaService.java#L197-L199)) |
| **HIP-03** | **Crítica** | Error silencioso contable/flujo | **Crédito consumible de reserva al 100% genera doble fallo:** (a) en pedido QR `DIGITAL` con total `0.00`, `verifyDigitalPayment` falla con 400 (`montoPagado <= 0`) dejando el pedido bloqueado; (b) una venta pagada 100% con crédito se guarda con `pagos = []` y `anularVenta` la rechaza con 409 ("turno ya cerrado") aunque el turno siga abierto. ([PublicKioskService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/PublicKioskService.java#L292-L325), [VentaService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/VentaService.java#L259-L263)) |
| **HIP-04** | **Alta** | Integridad financiera / Concurrencia | **Anulación retroactiva ilimitada en `CAJA-DIGITAL` y ausencia de bloqueo en `Venta`:** Como `CAJA-DIGITAL` nunca cierra, ventas históricas de semanas atrás pueden anularse; además `Venta` no tiene `@Version` ni `PESSIMISTIC_WRITE` en `anularVenta`, abriendo carrera de doble anulación sobre stock, entradas y aforo. ([Venta.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/model/Venta.java), [VentaService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/VentaService.java#L373-L454)) |
| **HIP-05** | **Alta** | Seguridad operacional / Negocio | **Contradicción de aforo entre reservas pagadas y venta de entradas:** Las reservas confirmadas/pagadas no reservan cupo en `BarEvent.maxCapacity` hasta el check-in en puerta; si las entradas vendidas cubren 100% del aforo, los clientes con mesa pagada son rechazados con 409 (o viceversa). ([EventAndTicketService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/EventAndTicketService.java#L204-L207), [ReservationService.java](file:///c:/Users/nicol/OneDrive/Escritorio/Proyectos%20VT/BAR-v4/backend/src/main/java/com/percy/cursos/service/ReservationService.java#L672-L681)) |
| **HIP-06** | **Alta** | Concurrencia | **Carreras críticas detectadas:** (a) `placeOrderBySession` valida `session.status` antes de bloquear la sesión (puede crear pedido sobre sesión `CLOSED`); (b) `PedidoService` y `PublicKioskService` no bloquean las filas de **insumos compartidos** de recetas (`receta_insumos`); (c) `ReceiptSeriesCounterService.nextFormattedNumberInTransaction` no adquiere lock de serie; (d) `QrOrderWorkflowService.claimSessionIfUnassigned` muta sesión sin lock. |
| **HIP-07** | **Alta** | Integridad de esquema / Ops | **Conflicto Flyway vs. `ReservationSchemaUpdater`:** En `prod` está activo Flyway (`V1__baseline.sql`) + `ddl-auto=validate`, pero `ReservationSchemaUpdater` ejecuta ~40 DDL `ALTER TABLE ... DROP/ADD CONSTRAINT` en cada reinicio (bloqueos `ACCESS EXCLUSIVE` y exige privilegios DDL al usuario runtime). Además Flyway está apagado en tests (`V1__baseline.sql` nunca se prueba automáticamente). |
| **HIP-08** | **Alta** | Seguridad (Auth / Rate-limit) | **Brechas de autenticación y rate limiting:** (a) `AuthController.pinLogin` filtra existencia de PIN inactivo sin sumar intento fallido; (b) `LoginAttemptService` y `KioskRateLimitService` son `ConcurrentHashMap` en memoria sin evicción y con clave `getRemoteAddr()` (riesgo de bloqueo global tras proxy mal configurado o crecimiento de memoria); (c) `POST /public/kiosk/entry/{token}` no tiene rate limit y muta mesa a `OCUPADA`; (d) `Usuario.modulosPermitidos` y switches `kitchenEnabled` / `waiterPersonalShiftEnabled` solo se validan en UI, nunca en backend. |
| **HIP-09** | **Media-Alta** | Negocio / Inventario / Flujos | **Desalineaciones de reglas operativas:** (a) `PedidoService.anularItem` siempre repone stock aunque el trago ya esté `EN_PREPARACION`/`ENTREGADO` (inflando inventario); (b) `recogerListosPorMesa` omite `sincronizarEstadoPedido`; (c) zonas con `requiresApproval=true` y `paymentMode!=NONE` saltan la aprobación; (d) cliente no puede cancelar reserva en `PENDING_PAYMENT`, bloqueando su teléfono todo el día; (e) `CAJA-PUERTA` bloqueada por mesas abiertas del salón; (f) `stockBajo` usa `<=` en servicio vs `<` en reporte. |
| **HIP-10** | **Media-Alta** | Zona horaria / Consistencia | **Mezcla de reloj del sistema vs. `America/Lima`:** Solo `PublicEventController` y `ShiftAutoCloseService` fijan `America/Lima`; `ReservationService`, `EventAndTicketService`, `ConsolidatedSummaryService` y `CashOpeningService` usan `LocalDate.now()` / `LocalDateTime.now()`. Si el contenedor corre sin `TZ=America/Lima` (ej. despliegue UTC), las noches de 19:00–23:59 se desplazan al día siguiente. |
| **HIP-11** | **Media** | Desempeño / BD | **Falta de índices y carga EAGER:** Solo 3 índices explícitos en 31 tablas (faltan en `pedidos`, `detalle_pedidos`, `ventas`, `pagos`, `qr_order_payments`, `table_sessions`, `mesas.qr_token`) + `FetchType.EAGER` en `Producto.receta` y `@ManyToOne` (alto riesgo de N+1 en KDS, caja y reportes). |
| **HIP-12** | **Media** | Frontend / Seguridad | **Rutas relativas hardcodeadas y fuga de chrome público:** 5 llamadas HTTP usan `/api/v1/...` en vez de `environment.apiUrl` (omitiendo `authInterceptor` en dev); `/m/:tableQrToken` no está en `esLogin()` y expone la barra lateral de personal mientras carga o falla; `nginx.conf` omite `Content-Security-Policy` y `Permissions-Policy`, pierde headers de seguridad en `location` de estáticos y fija `X-Forwarded-Proto $scheme` (siempre `http` tras proxy TLS). |
| **HIP-13** | **Media** | Accesibilidad (WCAG 2.2 AA) | **Gestión de foco y semántica de diálogos:** `0` invocaciones a `.focus()` en todo el frontend (sin focus trap ni restauración de foco); 12+ `.modal-overlay` sin `role="dialog"` / `aria-modal="true"` ni cierre con `Escape`; emojis de navegación sin `aria-hidden="true"`. |
| **HIP-14** | **Baja-Media** | Config / DevOps | **Desajuste en `DevResetController` y artefactos legados:** `DevResetController` lee `app.seed.demo` pero `application-dev.properties` define `app.seed.demo-staff`; `Dockerfile` ejecuta `-DskipTests`; `frontend/README.md` y `PASOS_REPLICAR.md` están desactualizados; Google Fonts se importa desde CDN externo (dependencia de internet en LAN de bar). |

---

## 2. Arquitectura de la Auditoría, Alcance ISO/IEC 25010:2023 y Ciclo Retomable

### 2.1 Cobertura de las 9 Características de ISO/IEC 25010:2023

| Característica ISO/IEC 25010:2023 | Foco específico en JaranaBar (BAR-v4) | Fases que la verifican |
|---|---|---|
| **1. Adecuación funcional** | Reglas POS, recetas/insumos 5 ml, multicaja, turnos mozo, QR self-ordering, reservas/adelantos, entradas/puerta, comprobantes SUNAT (DNI ≥ S/700, RUC, IGV 18%), reportes XLSX/PDF y **errores silenciosos**. | F3, F6 |
| **2. Eficiencia de desempeño** | Latencia p95 en pico nocturno (22 mesas, KDS, caja, kiosco, puerta), queries N+1, índices PostgreSQL, tamaño de bundles Angular, polling simultáneo (5–10 s), exportación de reportes grandes y consumo RAM/CPU Docker. | F1, F2, F8 |
| **3. Compatibilidad** | Interoperabilidad Frontend↔Backend (contratos JSON/HTTP, `BigDecimal`, fechas), Proxy Nginx↔Spring (`X-Forwarded-*`), PostgreSQL 16 + Flyway, navegadores móvil/desktop (Chrome, Safari iOS, Edge), lectura QR cámara (`BarcodeDetector` + fallback manual), impresión térmica y exportación XLSX/PDF/ICS. | F0, F6, F7 |
| **4. Capacidad de interacción** *(Usabilidad 2023)* | Operación táctil rápida en barra/salón/puerta con poca luz (tema oscuro/claro), targets ≥44 px, prevención de errores humanos (arqueo ciego, confirmación PIN, protección contra doble clic), WCAG 2.2 AA, responsive 320–1920 px. | F6, F7 |
| **5. Fiabilidad** | Integridad transaccional, concurrencia sin race conditions, idempotencia de pagos/webhooks, tolerancia a caídas de red móvil y reinicios de contenedores, respaldo/restauración `pg_dump` y auto-cierre 06:00. | F2, F4, F8 |
| **6. Seguridad** | OWASP ASVS L2 y Top 10: JWT, PIN HMAC-SHA256 + brute-force lockout, RBAC por endpoint y propiedad de recurso (IDOR), subida de comprobantes/QRs, anti-XSS/SQLi/CSRF, headers Nginx/Spring, secretos, aislamiento de perfiles `prod` vs `dev`. | F1, F5 |
| **7. Mantenibilidad** | Cumplimiento de `constitution.md`, análisis estático (SpotBugs/PMD/Checkstyle/ESLint/TS strict), complejidad ciclomática, cobertura de pruebas (JaCoCo/Vitest), deuda técnica, logs estructurados y trazabilidad de migraciones. | F1, F2, F3 |
| **8. Flexibilidad** *(Portabilidad 2023)* | Configuración 100% vía `.env`, portabilidad Docker Linux/Windows, parametrización de perfiles de negocio/zonas/cajas/métodos de pago, independencia de zona horaria (`America/Lima`) y futura ejecución CI/CD en GitHub Actions. | F0, F2, F8 |
| **9. Seguridad operacional (Safety)** *(Nueva en 2023)* | **Aplica en 3 puntos concretos de negocio:** (a) cumplimiento estricto de aforo físico máximo del local (`BarEvent.maxCapacity`) sin sobreventa ni conflictos con reservas; (b) prevención de pérdidas económicas/tributarias por errores silenciosos de caja o correlativos duplicados; (c) protección de datos personales de asistentes (DNI/teléfono/comprobantes con purga a 7 días). | F3, F4, F5, F8 |

### 2.2 Flujo de Ejecución en 9 Fases Independientes y Retomables

```mermaid
flowchart TD
    F0["Fase 0: Entorno QA Aislado y Baseline"] --> F1["Fase 1: Analisis Estatico, SAST y SCA"]
    F0 --> F2["Fase 2: BD, Flyway, Indices e Integridad"]
    F1 --> F3["Fase 3: Unitarias, Integracion y Reglas de Negocio"]
    F2 --> F3
    F3 --> F4["Fase 4: Concurrencia y Casos Extremos"]
    F3 --> F5["Fase 5: Seguridad OWASP ASVS L2 / Top 10 / DAST"]
    F4 --> F6["Fase 6: E2E Flujos Criticos, Docs y Regresion"]
    F5 --> F6
    F6 --> F7["Fase 7: Accesibilidad WCAG 2.2 AA, UX y Visual"]
    F6 --> F8["Fase 8: Carga, Resiliencia, Prod-Readiness y Go/No-Go"]
    F7 --> F8
```

---

## 3. Estrategia de Optimización de Tokens, Persistencia y Automatización

Esta arquitectura minimiza el consumo de tokens de IA y garantiza que la auditoría pueda pausarse y retomarse en cualquier fase sin perder contexto ni repetir inspecciones:

1. **Regla 80/20 Determinista vs. IA:**
   - **80% herramientas deterministas gratuitas/open-source** (Maven/JUnit/JaCoCo, Vitest, SpotBugs/PMD/Checkstyle, ESLint/`tsc`, Trivy, Gitleaks, Playwright + `@axe-core/playwright`, Lighthouse CI, OWASP ZAP baseline, k6, `pg_dump`/`EXPLAIN ANALYZE`): generan reportes estructurados (JSON/XML/HTML) a **0 tokens**.
   - **20% IA senior**: diseña escenarios de borde/errores silenciosos, interpreta únicamente los **resúmenes filtrados de fallos** (nunca logs crudos completos), cruza evidencia contra reglas de negocio y emite dictámenes técnicos.
2. **Estructura de Persistencia en Markdown (creada al aprobarse el plan):**
   - `docs/qa/00-estado-auditoria.md` — **Checkpoint maestro** (tabla de las 9 fases, estado, commit evaluado, bloqueos y próximo paso; único archivo obligatorio al retomar sesión).
   - `docs/qa/01-inventario-baseline.md` — Diagnóstico congelado del repositorio (evita volver a escanear los 32 controladores, 29 entidades y 21 pantallas en fases posteriores).
   - `docs/qa/fases/fase-00.md` … `fase-08.md` — Reporte acotado por fase (máx. ~200 líneas con resultados, métricas y rutas a evidencias).
   - `docs/qa/matriz-trazabilidad.md` — Fuente única de verdad del estado de cada módulo/requisito.
   - `docs/qa/registro-hallazgos.md` — Catálogo acumulado de defectos (`QA-001` en adelante) con severidad, evidencia reproducible y referencia a código.
   - `docs/qa/reporte-final-go-nogo.md` — Dictamen ejecutivo y técnico de liberación.
   - `qa-artifacts/` *(en `.gitignore`)* — Logs crudos, reportes HTML/XML/JSON, capturas Playwright, trazas k6 y dumps; los scripts extraen solo métricas y líneas de error al Markdown.
3. **Ejecución en Contenedores Efímeros (Cero contaminación del host y BD):**
   - Se utiliza un `docker-compose.qa.yml` aislado (red propia, base de datos efímera `jaranabar_qa` en tmpfs o volumen desechable, puertos alternos) y contenedores oficiales temporales (`maven:3.9-eclipse-temurin-21`, `node:22-slim`, `mcr.microsoft.com/playwright`, `grafana/k6`, `ghcr.io/zaproxy/zaproxy`, `aquasec/trivy`, `zricethezav/gitleaks`).
   - Las pruebas nuevas que se desarrollen en ejecución se guardarán como suites reutilizables (JUnit 5, Vitest, Playwright, k6) ejecutables sin IA.
4. **Hoja de Ruta de Integración con GitHub Actions:**
   - **Workflow 1 — PR Gate (`ci-pr.yml`, <8 min):** Postgres 16 service container -> Flyway `V1__baseline.sql` + `mvn test` (unitarias + integración) + JaCoCo + SpotBugs -> `npm ci` + `tsc --noEmit` + Vitest + `npm run build` + presupuesto de bundles -> Gitleaks.
   - **Workflow 2 — Pre-Release / Nightly (`qa-nightly.yml`, <20 min):** Levanta `docker-compose.qa.yml` -> Suite Playwright E2E + axe-core WCAG + visual regression -> OWASP ZAP baseline -> Trivy (FS + imágenes Docker) -> k6 smoke load.
   - **Workflow 3 — Release Gate (`qa-release.yml`):** Ejecuta prueba de migración + `apertura.sql` en BD limpia, verificación de `prod` profile (no demo, `ddl-auto=validate`), respaldo/restore `pg_dump` y publica artefactos de evidencia.

---

## 4. Mecanismo de Estados, Clasificación de Defectos y Criterios Go/No-Go

### 4.1 Estados de Evaluación (Sin Ambigüedades)

| Estado | Código | Regla estricta de asignación | ¿Habilita Producción? |
|---|---|---|---|
| **Aprobada** | `APROBADA` | 100% de los casos de prueba asignados ejecutados y en verde, métricas dentro de umbral, evidencia trazable adjunta (comando + SHA + artefacto), 0 defectos Bloqueantes/Críticos y 0 Altos abiertos. | **Sí** |
| **Fallida** | `FALLIDA` | ≥1 caso de prueba fallido o ≥1 defecto Bloqueante, Crítico o Alto confirmado con evidencia reproducible (incluye cualquier error silencioso de negocio). | **No (bloquea release)** |
| **Parcialmente evaluada** | `PARCIAL` | Evaluada solo en algunos niveles (ej. unitarias en verde pero sin E2E, concurrencia o seguridad) o únicamente por inspección estática. Debe indicar explícitamente qué falta. | **No** |
| **No evaluada** | `NO_EVALUADA` | Sin ejecución de pruebas todavía o bloqueada por dependencia anterior. Estado inicial por defecto de todo el sistema. | **No** |

### 4.2 Severidad de Hallazgos y Regla Go/No-Go

- **S0 — Bloqueante:** Pérdida/corrupción de dinero o datos, bypass de autenticación/RBAC, exposición de secretos, caída del sistema o falla de arranque en perfil `prod`.
- **S1 — Crítica:** Error silencioso de negocio con impacto financiero/tributario/aforo (ej. HIP-01 a HIP-05), condición de carrera explotable, vulnerabilidad OWASP Alta.
- **S2 — Media:** Error funcional con workaround, brecha WCAG 2.2 AA no bloqueante, degradación de desempeño p95 sobre umbral, falta de índices o headers de seguridad secundarios.
- **S3 — Baja:** Inconsistencias cosméticas, deuda técnica menor, documentación desactualizada.

**Criterio Global de Liberación (Go-Live Gate):**
- **GO:** **100 %** de los flujos críticos de negocio en estado `APROBADA`, 0 hallazgos S0, 0 hallazgos S1, 0 módulos críticos en `FALLIDA` o `NO_EVALUADA`, y plan firmado para S2 restantes.
- **NO-GO:** Cualquier hallazgo S0 o S1 abierto, cualquier flujo crítico de negocio en estado distinto de `APROBADA`, o fallo en verificación de recuperación/perfil `prod`.

### 4.3 Taxonomía Obligatoria de Reglas de Negocio y Parámetros Provisionales

- **Clasificación de reglas de negocio:** Cada regla evaluada en la matriz de trazabilidad se etiqueta explícitamente como `[CONFIRMADA]`, `[INFERIDA_CODIGO]` o `[PENDIENTE_VALIDACION_HUMANA]`. **Está prohibido modificar reglas comerciales basándose únicamente en hipótesis.**
- **Parámetros provisionales (no definitivos):** 22 mesas (`apertura.sql`), estimación provisional de 40–60 clientes concurrentes y 12 operadores; dispositivos objetivo: Android, iPhone, tablets, escritorio y pantallas TV/KDS.
- **Infraestructura de producción y proxy HTTPS:** Marcados como `PENDIENTE_CONFIRMACION` (sin presuponer Caddy/Nginx de host ni topología final).
- **Protecciones automáticas anti-destrucción:** Toda operación QA sobre contenedores/BD debe pasar primero por `qa/scripts/guard-qa-env.ps1` para impedir tocar volúmenes, puertos o contenedores ajenos al entorno QA (`bar-v4-qa`).
- **Optimización estricta de tokens:** Herramientas deterministas para verificaciones automatizables; prohibido releer archivos ya inventariados; logs completos en `qa-artifacts/`; resumen de métricas/fallos/hallazgos relevantes; sin agentes paralelos innecesarios; no repetir pruebas exitosas sin justificación técnica; no alterar pruebas para forzar resultados positivos; registrar explícitamente toda prueba omitida, bloqueada o no ejecutada.

---

## 5. Plan Detallado por Fases (Fases 0 a 8)

---

### Fase 0 — Entorno Aislado de QA, Baseline y Verificación de Build/Arranque

- **Objetivos:** Construir un entorno de QA completamente aislado y reproducible (sin alterar la BD ni el código de desarrollo), verificar compilación limpia backend/frontend/Docker y validar el comportamiento del perfil `prod` frente al perfil `dev`.
- **Alcance:** `docker-compose.yml`, `backend/Dockerfile`, `frontend/Dockerfile.multistage`, `frontend/nginx.conf`, `.env.example`, perfiles `prod`/`dev`, suite existente como línea base (`mvn test`, `npm test`, `npm run build`).
- **Herramientas:** Docker / Docker Compose, contenedores efímeros `maven:3.9-eclipse-temurin-21`, `node:22-slim`, `postgres:16-alpine`, PowerShell.
- **Metodología:**
  1. Levantar pila QA aislada (`jaranabar_qa`) con credenciales sintéticas de prueba y `SPRING_PROFILES_ACTIVE=prod`.
  2. Ejecutar build completo de imágenes Docker y pruebas existentes sin modificarlas para obtener el **baseline objetivo**.
  3. Probar matriz de arranque `prod`: arranque sin `JWT_SECRET` (debe fallar fast), arranque sin `APP_ADMIN_PASSWORD` en BD vacía (debe fallar fast), arranque con `APP_SEED_DEMO=true` en `prod` (no debe crear usuarios demo ni exponer `/api/v1/dev/*`).
- **Casos de prueba:**
  - `TC-F0-01`: `docker compose config --quiet` valida sintaxis sin errores ni secretos embebidos.
  - `TC-F0-02`: Build Docker multi-stage backend y frontend completan con exit code 0 y healthchecks en estado `healthy`.
  - `TC-F0-03`: Perfil `prod` rechaza arranque ante ausencia de `JWT_SECRET` o `DB_PASSWORD` (fail-fast).
  - `TC-F0-04`: Perfil `prod` con `APP_SEED_DEMO=true` bloquea cuentas demo y responde 404/403 en `/api/v1/dev/reset-enabled` y `/reset-operations`.
  - `TC-F0-05`: Ejecución línea base de las 108 pruebas backend (contra Postgres `jaranabar_test` efímero) y 14 specs frontend (Vitest).
  - `TC-F0-06`: Verificar presupuesto de bundles Angular (`<= 700 kB` warn / `1.5 MB` error) y `anyComponentStyle`.
- **Métricas de calidad (ISO 25023):** Tasa de éxito de build (`100%`), tiempo de arranque a `healthy` (`<= 45 s`), tasa de pase baseline de suite existente (`100%`), tamaño bundle inicial (`<= 700 kB`).
- **Criterios de aceptación:** Entorno QA aislado operativo y destructible a voluntad; baseline documentado con números reales; perfil `prod` cumple fail-fast y aislamiento de `dev`.
- **Evidencias requeridas:** Logs de build Docker, salida de `docker compose ps`, reportes Surefire XML y Vitest JSON en `qa-artifacts/f0/`, tabla baseline en `docs/qa/01-inventario-baseline.md`.
- **Dependencias:** Ninguna (puerta de entrada de todo el plan).
- **Prioridad:** P0 (Crítica — habilitadora).
- **Riesgos:** Diferencias de red/puertos con contenedores existentes del desarrollador; solución: proyecto Compose independiente (`-p bar-v4-qa`) y puertos dedicados (`19180-19182`).
- **Entregables:** `docs/qa/00-estado-auditoria.md`, `docs/qa/01-inventario-baseline.md`, `docs/qa/fases/fase-00.md`, plantilla `docker-compose.qa.yml` (en carpeta QA aislada).
- **Estrategia de optimización de tokens:** Congelar el inventario técnico en `01-inventario-baseline.md` una sola vez; redireccionar logs de Maven/npm/Docker a archivo y enviar a la IA solo conteos de pruebas, tiempos y errores filtrados.

---

### Fase 1 — Análisis Estático, Calidad de Código, Deuda Técnica y Cadena de Suministro (SAST / SCA)

- **Objetivos:** Medir mantenibilidad, detectar bugs estáticos, malas prácticas, violaciones a `constitution.md`, vulnerabilidades en dependencias (CVEs), secretos filtrados y debilidades en Dockerfiles/Nginx sin ejecutar aún pruebas funcionales.
- **Alcance:** Todo `backend/src`, `frontend/src`, `pom.xml`, `package-lock.json`, `Dockerfile*`, `nginx.conf`, `scripts/*`, historial git reciente.
- **Herramientas (100% OSS/gratuitas en contenedores):**
  - **Backend Java:** SpotBugs + FindSecBugs, PMD, Checkstyle, `mvn dependency:analyze`, JaCoCo (medición de cobertura base).
  - **Frontend TS/Angular:** `tsc --noEmit` + prueba en seco con `--strict` (reporte de brechas de tipado sin modificar `tsconfig.json`), ESLint + `@angular-eslint` (en ejecución efímera), Prettier `--check`.
  - **Seguridad estática y SCA:** Trivy (`fs` + `config` + `image`), Gitleaks (escaneo de secretos en repo e historial), Hadolint (Dockerfiles), Semgrep OSS (reglas Java Spring / TypeScript / OWASP).
- **Metodología:** Ejecutar analizadores en contenedores efímeros con salida SARIF/JSON; un script local consolida totales por severidad y deduplica hallazgos antes del triaje asistido por IA.
- **Casos de prueba:**
  - `TC-F1-01`: Escaneo Gitleaks de repositorio e historial completo (verificar 0 credenciales, tokens, claves o `.env` comprometidos).
  - `TC-F1-02`: Trivy SCA en `pom.xml`, `package-lock.json` e imágenes Docker (`postgres:16-alpine`, `eclipse-temurin:21-jre`, `nginx:1.27-alpine`).
  - `TC-F1-03`: SpotBugs/FindSecBugs + Semgrep Java (SQLi, `try/catch` vacíos prohibidos por `constitution.md`, APIs criptográficas deprecadas como `SignatureAlgorithm.HS256`, manejo de streams/recursos).
  - `TC-F1-04`: Auditoría de tipado y formato Frontend (`tsc --noEmit`, dry-run `strict`/`strictTemplates`, Prettier check, detección de URLs `/api/v1` hardcodeadas `HIP-12` y APIs DOM inseguras).
  - `TC-F1-05`: Hadolint + Trivy misconfig sobre `Dockerfile`, `Dockerfile.multistage`, `docker-compose.yml` y `nginx.conf`.
  - `TC-F1-06`: Auditoría de cumplimiento de `constitution.md` (código en inglés/comentarios en español, ausencia de `try/catch` vacíos, logs estructurados, sin secretos hardcodeados).
- **Métricas de calidad (ISO 25023):** CVEs Críticos/Altos con fix disponible (`0`), secretos expuestos (`0`), defectos SAST Críticos/Altos confirmados (`0`), bloques `try/catch` vacíos (`0`), cobertura línea/rama baseline (registrar % real Backend/Frontend), deuda de tipado `strict` (conteo cuantificado).
- **Criterios de aceptación:** 0 secretos filtrados, 0 vulnerabilidades SAST/SCA Críticas explotables sin mitigación documentada, reporte completo de cobertura baseline y cumplimiento de `constitution.md`.
- **Evidencias requeridas:** Reportes SARIF/JSON en `qa-artifacts/f1/` (Trivy, Gitleaks, SpotBugs, Semgrep, JaCoCo, Vitest coverage) y resumen triado en `docs/qa/fases/fase-01.md`.
- **Dependencias:** Fase 0.
- **Prioridad:** P0 (Alta — detecta riesgos masivos a bajo costo).
- **Riesgos:** Falsos positivos en SAST/Semgrep o alertas por versión reciente de Spring Boot 4.1.1 / Angular 22; mitigación: triaje técnico basado en alcanzabilidad real.
- **Entregables:** `docs/qa/fases/fase-01.md`, alta de hallazgos en `docs/qa/registro-hallazgos.md`, mapa de cobertura base por módulo.
- **Estrategia de optimización de tokens:** Ninguna lectura masiva de código fuente por la IA; los analizadores emiten JSON y un script de resumen pasa únicamente el top de hallazgos únicos (archivo, línea, regla, mensaje) para triaje.

---

### Fase 2 — Auditoría de Base de Datos, Migraciones Flyway, Índices e Integridad de Esquema

- **Objetivos:** Garantizar que el esquema PostgreSQL 16 es consistente entre Flyway `V1__baseline.sql`, las 29 entidades JPA, los migradores Java de arranque y `scripts/apertura.sql`; evaluar integridad referencial, restricciones, índices y planes de consulta reales.
- **Alcance:** `V1__baseline.sql`, `ReservationSchemaUpdater`, `PostgresWaiterShiftMigration`, `LegacyPinMigration`, `DataInitializer`, `CashRegisterBootstrapService`, `scripts/apertura.sql`, `scripts/limpiar-demo.ps1`, las 31 tablas y repositorios JPA.
- **Herramientas:** PostgreSQL 16 (`psql`, `EXPLAIN (ANALYZE, BUFFERS)`, `pg_stat_statements`), Flyway (arranque en `prod`), Maven/Spring Boot `ddl-auto=validate`.
- **Metodología:**
  1. Probar arranque en BD limpia con Flyway activado + `hibernate.ddl-auto=validate` (verificar que `V1__baseline.sql` coincide 100% con todas las entidades JPA).
  2. Probar idempotencia de arranque repetido (reiniciar backend 3 veces sobre la misma BD) y auditar los ~40 DDL de `ReservationSchemaUpdater` (`HIP-07`), verificando si fallan con un usuario PostgreSQL sin permisos DDL (principio de mínimo privilegio).
  3. Ejecutar `scripts/apertura.sql` en BD QA clonada y verificar sus aserciones, integridad de `receta_insumos` y ausencia de corrupción en secuencias/correlativos.
  4. Medir planes de ejecución (`EXPLAIN ANALYZE`) y consultas SQL generadas (N+1 por `FetchType.EAGER` en `Producto.receta` y `@ManyToOne`) con dataset sintético realista (p. ej. 10,000 ventas, 30,000 detalles, 2,000 reservas, 500 turnos).
- **Casos de prueba:**
  - `TC-F2-01`: Validación Flyway `V1__baseline.sql` + `ddl-auto=validate` en BD virgen (cero errores de esquema).
  - `TC-F2-02`: Verificación de `HIP-07`: arranque en `prod` con usuario DB solo DML (`SELECT/INSERT/UPDATE/DELETE`, sin `ALTER`) y auditoría de locks `ACCESS EXCLUSIVE` de `ReservationSchemaUpdater`.
  - `TC-F2-03`: Idempotencia de runners al reiniciar (`DataInitializer`, `CashRegisterBootstrapService`, `LegacyPinMigration`, `PostgresWaiterShiftMigration`) sin duplicar cajas, roles, métodos de pago ni stock.
  - `TC-F2-04`: Ejecución seca de `apertura.sql` y `limpiar-demo.ps1` en BD QA: verifica que `receipt_series_counters`, `usuarios`, `cash_registers` y `payment_method_settings` se preservan intactos y que no se reutilizan correlativos fiscales.
  - `TC-F2-05`: Integridad de constraints (`CHECK`, `UNIQUE`, `FK`): probar que la BD rechaza montos negativos donde no aplica, correlativos duplicados `(serie_comprobante, numero_comprobante)`, `operation_code` duplicado en `qr_order_payments` (verificar ausencia de UK en BD), `qr_token` duplicado en `mesas`, y estados inválidos.
  - `TC-F2-06`: Análisis de índices y N+1 (`HIP-11`): `EXPLAIN (ANALYZE, BUFFERS)` en top 10 consultas críticas (KDS FIFO, pedidos activos por mesa, reportes por rango de fechas, consolidado de caja, disponibilidad de reservas, catálogo con recetas) sobre dataset de volumen medio.
- **Métricas de calidad (ISO 25023):** Divergencias Flyway vs. JPA (`0`), consultas críticas con `Seq Scan` sobre >10k filas (`0` sin justificación), ratio de queries N+1 en listados (`<= 3` queries por endpoint de listado), tiempo de query p95 (`<= 50 ms`).
- **Criterios de aceptación:** Esquema validado en limpio; riesgos de DDL en `prod` e índices faltantes cuantificados con planes `EXPLAIN ANALYZE`; `apertura.sql` validado sin pérdida de correlativos.
- **Evidencias requeridas:** Logs de arranque Flyway/Hibernate, salida `EXPLAIN (ANALYZE, BUFFERS)`, conteo SQL de Hibernate por endpoint, reporte en `docs/qa/fases/fase-02.md`.
- **Dependencias:** Fase 0.
- **Prioridad:** P0 (Crítica — base de integridad de datos y rendimiento).
- **Riesgos:** `apertura.ps1` destruye operaciones si se ejecutara por error en BD real; mitigación: ejecutar **únicamente** `apertura.sql` dentro del contenedor `bar-database-qa` efímero.
- **Entregables:** `docs/qa/fases/fase-02.md`, catálogo de índices recomendados y dictamen Flyway vs. `ReservationSchemaUpdater`.
- **Estrategia de optimización de tokens:** Scripts SQL automatizados extraen en una sola ejecución el catálogo de índices, constraints y `EXPLAIN` en formato compacto Markdown; la IA solo analiza anomalías y planes lentos.

---

### Fase 3 — Pruebas Unitarias, de Integración, Lógica de Negocio y Errores Silenciosos

- **Objetivos:** Validar exhaustivamente todas las reglas de negocio, invariantes contables/tributarias, zona horaria y los **errores silenciosos** (`HIP-01` a `HIP-05`, `HIP-09`, `HIP-10`) mediante pruebas automatizadas reproducibles en Backend (JUnit 5 + Spring Boot + Postgres QA) y Frontend (Vitest).
- **Alcance:** Los 12 módulos funcionales (`M01`–`M12`), con foco especial en módulos con baja cobertura actual y reglas de negocio complejas: recetas/insumos, multicaja, turnos personales de mozo, crédito consumible de reservas, anulaciones, comprobantes SUNAT, reportes/exportaciones, zona horaria `America/Lima`, y componentes/páginas Angular sin `*.spec.ts`.
- **Herramientas:** JUnit 5, Mockito, Spring Boot Test + MockMvc, PostgreSQL 16 QA, JaCoCo, Vitest + jsdom (`@angular/build:unit-test`), Apache POI / OpenPDF (verificación programática de archivos exportados).
- **Metodología:**
  1. Diseñar e implementar (en rama/suite de pruebas QA autorizada) casos de prueba dirigidos a **confirmar o refutar** cada hipótesis silenciosa (`HIP-01`..`HIP-10`).
  2. Aplicar partición de equivalencia y análisis de valores límite (ISO/IEC/IEEE 29119-4) en montos, impuestos (IGV 18% y redondeo `HALF_UP`), umbrales SUNAT (S/ 699.99 vs S/ 700.00), stock (0, mínimo, 1 dosis restante), fechas de corte y tolerancias de apertura/puerta.
  3. Ejecutar pruebas de reconciliación financiera de ciclo completo: *Apertura -> Compras -> Ventas (Mesa, Rápida, QR Digital, QR Efectivo, Mixto, Crédito Reserva, Entradas Puerta) -> Anulaciones -> Mermas -> Turno Mozo + Sencillo -> Cierre Ciego -> Reportes JSON/XLSX/PDF* verificando que los totales cuadren al céntimo (`0.00` de desviación).
  4. Ejecutar pruebas con reloj/zona horaria UTC vs. `America/Lima` a las `23:30` y `00:30` hora local (`HIP-10`).
  5. Completar pruebas unitarias Frontend en los servicios/páginas críticos descubiertos sin tests (`AuthService`, `SecureImageService`, `KioskService`, `kiosk-ticket-pdf`, `cash-denomination-counter`, `cash-opening-form`, `qr-orders-panel`, `login`, `waiter-shift`, `cash-consolidated`).
- **Casos de prueba clave:**
  - `TC-F3-01` (**HIP-01**): Cajero entrega sencillo (`openingFloat = S/ 100`) a mozo -> mozo cobra en efectivo y cierra turno -> verificar si el arqueo esperado de caja física cuadra o pierde `S/ 100`, y verificar `ReportService.waiterCash`.
  - `TC-F3-02` (**HIP-02**): Verificar un pedido QR digital (abre `CAJA-DIGITAL`) -> cerrar todas las cajas físicas (y correr `ShiftAutoCloseService` 06:00) -> intentar crear pedido POS y consultar `/hay-turno-abierto` (debe rechazar con caja cerrada).
  - `TC-F3-03` (**HIP-03**): Reserva pagada con crédito consumible S/ 250 -> pedido QR Digital de S/ 250 (total a pagar `0.00`) -> verificar flujo completo; además, venta POS de S/ 250 cubierta 100% con crédito -> intentar anularla dentro del mismo turno abierto.
  - `TC-F3-04` (**HIP-04**): Venta `CAJA-DIGITAL` con fecha de hace 15 días -> intentar anularla hoy (no debe permitirse anulación retroactiva fuera de jornada).
  - `TC-F3-05` (**HIP-05**): Evento con `maxCapacity = 20`: 1 reserva confirmada/pagada de 10 personas + venta de entradas en puerta -> verificar que no se pueda sobrevender el aforo ni rechazar a la reserva pagada al llegar.
  - `TC-F3-06` (**HIP-09a/b**): Anular ítem ya en estado `EN_PREPARACION` / `ENTREGADO` (verificar si infla stock erróneamente); ejecutar `recogerListosPorMesa` y validar sincronización de `Pedido.estado`.
  - `TC-F3-07` (**HIP-09c/d/e/f**): Reserva en zona `requiresApproval=true` + `DEPOSIT` (validar si omite aprobación); cancelación pública en `PENDING_PAYMENT` y re-reserva mismo teléfono; cierre de `CAJA-PUERTA` con mesas abiertas en salón; paridad de umbral de stock bajo entre `/stock-bajo` y reporte `inventory`.
  - `TC-F3-08` (**HIP-10**): Ejecutar pruebas de reservas, check-in, eventos y consolidado con JVM en `TZ=UTC` a las `2026-12-18T03:30:00Z` (= `22:30` hora Lima del día 17) y validar consistencia de fecha de servicio.
  - `TC-F3-09`: Reconciliación financiera integral: `Boleta >= S/ 700` exige DNI 8 dígitos + nombre; `Factura` exige RUC 11 dígitos válido (`10/15/17/20`); división de pagos mixtos (Efectivo + Yape + Plin + Tarjeta) con vuelto exacto; `subtotal + igv == total` sin errores de centavos en 50 combinaciones de precios.
  - `TC-F3-10`: Ciclo de recetas/insumos (`receta_insumos`): venta de 2 cócteles con insumo compartido (ej. Pisco Quebranta 5 ml + hielo 100 g) -> verificar stock dinámico disponible, bloqueo al agotar insumo, merma y compra de insumo con reactivación automática.
  - `TC-F3-11`: Reconciliación Reportes JSON vs. Exportación `.xlsx` (Apache POI) vs. `.pdf` (OpenPDF) para los 6 tipos de reporte (`cash`, `waiter-cash`, `sales`, `staff`, `admissions`, `inventory`).
  - `TC-F3-12`: Suite Vitest para módulos Frontend sin cobertura crítica (`AuthService` exp/roles/módulos, `SecureImageService` allowlist/revoke, `kiosk-ticket-pdf` generación `%PDF-1.4`, `cash-denomination-counter` precisión en céntimos, `login`, `waiter-shift`, `qr-orders-panel`).
- **Métricas de calidad (ISO 25023):** Tasa de pase de pruebas funcionales/reglas (`100%` para Go-Live), desviación contable en reconciliación (`S/ 0.00`), cobertura de líneas en servicios críticos backend (`>= 80%`), cobertura en servicios/lógica crítica frontend (`>= 70%`), errores silenciosos abiertos (`0`).
- **Criterios de aceptación:** Todas las hipótesis `HIP-01`..`HIP-10` verificadas con pruebas automatizadas (pasando si eran falsas alarmas, o registradas como defectos `QA-XXX` reproducibles si se confirman); reconciliación financiera sin desviaciones.
- **Evidencias requeridas:** Reportes Surefire XML, reporte JaCoCo, reporte Vitest JSON/coverage, logs de reconciliación financiera en `qa-artifacts/f3/` y resumen en `docs/qa/fases/fase-03.md`.
- **Dependencias:** Fases 0, 1 y 2.
- **Prioridad:** P0 (Máxima — corazón del valor de negocio).
- **Riesgos:** Alta densidad de reglas interdependientes entre módulos (reservas ↔ sesiones ↔ QR ↔ ventas ↔ caja ↔ inventario); mitigación: pruebas de escenario compuesto por dominio con fixtures deterministas.
- **Entregables:** `docs/qa/fases/fase-03.md`, actualización de `matriz-trazabilidad.md` y `registro-hallazgos.md`, suite automatizada reutilizable.
- **Estrategia de optimización de tokens:** Agrupar la ejecución en lotes por dominio (`mvn test -Dtest=...`, `npx vitest run ...`), analizar únicamente aserciones fallidas y diferencias de saldo.

---

### Fase 4 — Pruebas de Concurrencia, Condiciones de Carrera y Casos Extremos (Edge Cases)

- **Objetivos:** Comprobar que el sistema preserva la integridad de datos, dinero, stock, mesas, correlativos y aforo bajo acceso concurrente real de múltiples operadores y clientes, y ante entradas límite/anómalas.
- **Alcance:** Todas las zonas con estado compartido mutable (`Producto`/`receta_insumos`, `Mesa`, `TableSession`, `Pedido`, `Venta`, `TurnoCaja`, `WaiterShift`, `ReceiptSeriesCounter`, `BarEvent`/`TicketTier`/`IssuedTicket`, `Reservation`, `QrOrderPayment`).
- **Herramientas:** JUnit 5 + `ExecutorService` + `CyclicBarrier` / `CountDownLatch` contra PostgreSQL 16 real (pruebas de concurrencia deterministas en Backend), k6 (ráfagas HTTP paralelas).
- **Metodología:** Lanzar `N` hilos sincronizados (`CyclicBarrier`, `N = 5..20`) sobre operaciones críticas y validar **invariantes post-condición** (exactamente 1 ganador cuando corresponde, suma de stock nunca negativa, sin deadlocks PostgreSQL `40P01`, respuestas HTTP `409 Conflict` limpias y jamás `500`).
- **Casos de prueba:**
  - `TC-F4-01` (**HIP-06b**): 10 pedidos concurrentes (POS + QR) de distintos cócteles que comparten el mismo insumo (`Pisco quebranta · 5 ml`) con stock suficiente solo para 3 bebidas -> stock final `>= 0`, exacto número de éxitos, 0 `500` y 0 oversell.
  - `TC-F4-02` (**HIP-06a**): Carrera simultánea `TableSessionService.closeSession` vs `PublicKioskService.placeOrderBySession` -> imposible crear pedido en sesión `CLOSED` ni reabrir mesa cerrada.
  - `TC-F4-03` (**HIP-04**): 5 peticiones simultáneas `POST /api/v1/ventas/{id}/anular` sobre la misma venta con entradas y stock -> exactamente 1 anulación exitosa, stock e `IssuedTicket`/`currentAttendance` revertidos una sola vez.
  - `TC-F4-04` (**HIP-06c**): Emisión simultánea de comprobantes POS (`T001`/`B001`) + cierre/handover masivo de turnos de mozo (`nextFormattedNumberInTransaction`) -> 0 duplicados, 0 `500`, correlativos estrictamente crecientes.
  - `TC-F4-05`: 10 escaneos simultáneos del mismo `IssuedTicket` QR en puerta (`scanTicket`) -> exactamente 1 ingreso admitido, `currentAttendance` incrementa en `+1`, 9 rechazos claros con detalle de hora/operador.
  - `TC-F4-06`: Carrera `trasladarMesa(A->B)` y `trasladarMesa(B->A)` simultáneos (verificar ordenamiento de locks sin deadlock `40P01`); doble `claim` de `TableSession` por 2 mozos distintos (solo 1 asignado).
  - `TC-F4-07`: 10 clientes simultáneos enviando el mismo `operationCode` Yape/Plin en pedidos QR o reservas distintas -> exactamente 1 aceptado.
  - `TC-F4-08`: Carrera `expireNoShowReservations` (`@Scheduled`) vs `checkInGuest` / subida de comprobante justo en el segundo límite de expiración (`paymentExpiresAt`).
  - `TC-F4-09`: Casos extremos (Edge Cases): carrito vacío, cantidad `0` / `-1` / `Integer.MAX_VALUE`, precio `0.00`, nombre con emojis/tildes/500 caracteres, DNI/RUC con espacios o letras, archivo imagen corrupto de 0 bytes / 3.01 MB / 5.1 MB / polyglot PHP-JPEG, reserva a las `23:59` o en día bloqueado, cambio de precio de producto entre creación de comanda y cobro, desactivación del último `ROLE_ADMIN`.
- **Métricas de calidad (ISO 25023):** Violaciones de invariantes de concurrencia (`0`), deadlocks no manejados (`0`), errores HTTP `500` ante colisiones o inputs extremos (`0`), tasa de respuestas `409`/`400` controladas (`100%`).
- **Criterios de aceptación:** 100% de invariantes de concurrencia y edge cases validados sin corrupción de datos ni errores 500; cualquier condición de carrera confirmada queda aislada en test reproducible.
- **Evidencias requeridas:** Suite de tests de concurrencia + logs de resultados y métricas de contención en `qa-artifacts/f4/`, informe `docs/qa/fases/fase-04.md`.
- **Dependencias:** Fases 2 y 3.
- **Prioridad:** P0 (Crítica — un bar en viernes noche opera 100% en concurrencia).
- **Riesgos:** Flakiness por timing; mitigación: sincronización estricta con `CyclicBarrier` y repetición en bucle (`@RepeatedTest(5)`).
- **Entregables:** `docs/qa/fases/fase-04.md`, tests de concurrencia deterministas reutilizables, actualización de hallazgos.
- **Estrategia de optimización de tokens:** Pruebas escritas como JUnit 5 deterministas que reportan PASS/FAIL exacto; la IA interviene solo para diagnosticar causas raíz de fallos o deadlocks.

---

### Fase 5 — Auditoría de Seguridad Aplicativa y Perimetral (OWASP ASVS L2 / Top 10 / DAST)

- **Objetivos:** Verificar la postura de seguridad de extremo a extremo contra OWASP ASVS Nivel 2 y OWASP Top 10 (2021): autenticación, autorización/RBAC, IDOR, protección contra fuerza bruta, carga de archivos, inyecciones, criptografía, configuración de headers Nginx/Spring, webhooks y superficie pública.
- **Alcance:** Los 32 controladores (especialmente superficie `permitAll`), `SecurityConfig`, `JwtService`, `JwtAuthenticationFilter`, `PinLookup`, `LoginAttemptService`, `KioskRateLimitService`, `FileStorageService`, `StoredFileController`, `PaymentWebhookController`, `DevResetController`, `frontend/nginx.conf` y almacenamiento de sesión Angular.
- **Herramientas:** Spring Security Test / MockMvc (matriz RBAC automatizada), OWASP ZAP Baseline/API scan (contenedor `ghcr.io/zaproxy/zaproxy`, modo pasivo + pruebas activas seguras en QA), `curl`/PowerShell/Python scripts de verificación de headers, CORS y rate-limit.
- **Metodología:**
  1. **Matriz automatizada RBAC + IDOR:** Probar sistemáticamente todos los endpoints contra los 6 perfiles (`ANON`, `MESERO`, `BARTENDER`, `HOST`, `CAJERO`, `ADMIN`) y entre dos usuarios del mismo rol (ej. Mesero A intentando leer comprobante o cerrar/anular mesa de Mesero B).
  2. **Pruebas de Autenticación, JWT y PIN:** Expiración, alteración de firma/claim `rol`, algoritmo `none`, revocación inmediata al desactivar usuario (`activo=false`), lockout de 5 intentos en `/login`, `/pin-login` y PIN admin, verificación de `HIP-08` (oráculo de PIN inactivo, `X-Forwarded-For` spoofing a través de Nginx vs directo a backend).
  3. **Pruebas de Superficie Pública y Webhooks:** Rate limiting en kiosco y reservas (`HIP-08c` `/entry/{token}`), enumeración de tokens/códigos, validación de firma HMAC-SHA256 y anti-replay en `PaymentWebhookController`, exposición de `soloInsumo` en `GET /api/v1/productos/{id}`.
  4. **Pruebas de Carga y Descarga de Archivos:** Path traversal (`../`, URL-encoded, null bytes), MIME spoofing (SVG/HTML/EXE renombrado a `.jpg`), tamaño >3 MB / >5 MB, aislamiento entre `reservation-receipts` y `payment-receipts`, `Cache-Control: no-store, private`.
  5. **Seguridad Perimetral y Cliente (Nginx + Angular):** Inspección de headers HTTP en rutas `/`, `/api/*`, `/logo.svg` y `*.js` (`HIP-12`), CSP, `Permissions-Policy`, `X-Frame-Options`, `Referrer-Policy`, CORS con orígenes maliciosos, XSS reflejado/almacenado (notas de preparación, nombres de clientes/reservas/mesas), y verificación de que errores 4xx/5xx no filtren stacktraces ni esquema SQL (`constitution.md`).
  6. **Escaneo DAST:** Ejecutar OWASP ZAP contra el stack QA (`http://bar-frontend-qa`).
- **Casos de prueba:**
  - `TC-F5-01` (OWASP A01): Matriz automatizada RBAC sobre los 32 controladores × 6 roles (100% de accesos indebidos retornan 401/403).
  - `TC-F5-02` (OWASP A01 / IDOR): Mesero A intenta acceder a `GET /api/v1/files/payment-receipts/{fileName}` de sesión de Mesero B, liberar su mesa, anular su pedido o cerrar su `WaiterShift`; usuario con `modulosPermitidos` restringido intenta llamar API directamente (`HIP-08d`).
  - `TC-F5-03` (OWASP A07): Manipulación de JWT (firma inválida, `alg: none`, `rol` elevado en payload, token vencido, usuario desactivado en caliente); verificación de bloqueo tras 5 intentos fallidos y verificación de oráculo de PIN inactivo (`HIP-08a`).
  - `TC-F5-04` (OWASP A04/A07): Prueba de `X-Forwarded-For` spoofing a través de Nginx (`bar-frontend`) verificando que Nginx sobrescribe la IP real y evaluando impacto de bucket compartido detrás de proxy (`HIP-08b`); prueba de inundación en `POST /api/v1/public/kiosk/entry/{tableQrToken}` (`HIP-08c`).
  - `TC-F5-05` (OWASP A03/A04): Payloads XSS y SQLi en `notasPreparacion`, `contactName`, `guestName`, `motivo`, `referenciaCliente`, búsqueda por RUC/nombre y exportación XLSX/PDF (verificar CSV/Formula Injection `=CMD|...` en Excel Apache POI!).
  - `TC-F5-06` (OWASP A05/A08): Subida de archivos maliciosos (SVG con `<script>`, HTML con extensión `.png`, archivo de 4 MB, nombre `../../etc/passwd`), verificación de magic bytes y path traversal en `StoredFileController`.
  - `TC-F5-07` (OWASP A05): Auditoría de headers HTTP en todas las rutas de Nginx (`/` , `/api/...`, `/main-*.js`, `/logo.svg`), política CORS con `Origin: https://evil.example`, y verificación de `X-Forwarded-Proto` (`HIP-12`).
  - `TC-F5-08` (OWASP A08/A09): Validación de `PaymentWebhookController` deshabilitado en `prod`, firma HMAC inválida/ausente en `dev`, registro completo de auditoría (`HistorialAcceso`, `Anulacion`, `CashAuditEvent`, `DoorAuditEvent`) y no-exposición de stacktraces en respuestas 500.
  - `TC-F5-09`: Escaneo OWASP ZAP Baseline sobre el stack QA completo.
- **Métricas de calidad (ISO 25023 / ASVS):** Cobertura de matriz RBAC (`100%` de endpoints), vulnerabilidades OWASP Críticas/Altas (`0`), bypass de autorización/IDOR (`0`), fugas de stacktrace/datos internos (`0`), cumplimiento de controles aplicables ASVS L2 (`>= 95%`, 100% en críticos).
- **Criterios de aceptación:** 0 hallazgos de seguridad S0/S1 abiertos; matriz RBAC 100% verificada; uploads y webhook validados; headers de seguridad auditados con plan claro de endurecimiento.
- **Evidencias requeridas:** Matriz RBAC en verde/rojo, reporte HTML/JSON de OWASP ZAP, capturas de curl/headers en `qa-artifacts/f5/`, informe `docs/qa/fases/fase-05.md`.
- **Dependencias:** Fases 0, 1 y 3.
- **Prioridad:** P0 (Crítica — la app expone rutas públicas, pagos digitales, archivos y PII).
- **Riesgos:** Confundir límites esperados de entorno HTTP local (sin TLS) con fallos de producción (HSTS/Secure cookies); mitigación: evaluar TLS/HSTS como requisito explícito de despliegue en proxy host (Caddy/Nginx Valetec) en Fase 8.
- **Entregables:** `docs/qa/fases/fase-05.md`, matriz RBAC automatizada reutilizable, registro de vulnerabilidades priorizadas.
- **Estrategia de optimización de tokens:** Matriz RBAC ejecutada como test parametrizado JUnit/MockMvc (1 ejecución prueba ~180 combinaciones a 0 tokens); ZAP genera JSON filtrado por severidad `>= Medium`.

---

### Fase 6 — Pruebas End-to-End (E2E) de Flujos Críticos, Documentos Generados y Regresión

- **Objetivos:** Verificar en navegador real contra el stack completo (`Nginx + Angular + Spring Boot + PostgreSQL`) que los flujos críticos de negocio funcionan de extremo a extremo sin errores de consola, sin peticiones fallidas inesperadas, y que todos los documentos generados (PDF, XLSX, QR, pase PNG, `.ics`, impresión térmica) son válidos.
- **Alcance:** Las 21 rutas Angular y los 7 viajes completos de usuario (*User Journeys*): (1) Operación de salón POS completa, (2) Kiosco QR cliente -> verificación/cobro -> KDS -> entrega, (3) Reserva pública -> comprobante -> aprobación puerta -> check-in -> consumo con crédito, (4) Evento -> emisión entradas -> escaneo puerta -> control aforo, (5) Turno mozo -> sencillo -> cobros -> cierre -> consolidado, (6) Inventario -> compra -> receta -> merma -> stock bajo, (7) Reportes -> exportación XLSX/PDF + auditoría + configuración.
- **Herramientas:** Playwright (contenedor oficial `mcr.microsoft.com/playwright`, Chromium + emulación WebKit/móvil), scripts de verificación de binarios generados (`%PDF-1.4`, ZIP/XLSX, PNG, `.ics`), inspección de `console.error` y `pageerror`.
- **Metodología:** Ejecutar journeys encadenados en Playwright sobre BD QA inicializada limpiamente, verificando tanto el estado visual en UI como la persistencia real vía API/BD; incluir captura automática de trace/video solo ante fallo.
- **Casos de prueba:**
  - `TC-F6-01`: **Journey Salón + KDS + POS:** Login Admin/Mesero (usuario y PIN) -> abrir caja con conteo de billetes -> abrir mesa -> enviar comanda mixta (cerveza directa + cóctel con preparación) -> Bartender procesa en `/barra` -> Mesero recoge/entrega en `/servicio` -> Cobro mixto (Efectivo + Yape) con Boleta/Factura -> vista de comprobante e impresión `@media print` -> reimpresión y anulación con PIN Admin en `/caja/comprobantes` -> arqueo ciego y cierre.
  - `TC-F6-02`: **Journey Kiosco QR Público:** Escanear `/m/:tableQrToken` (verificar `HIP-12` ausencia de sidebar staff!) -> redirección a `/kiosk/s/:sessionToken` -> pedir producto -> estado en vivo (polling 5s) -> descarga de comprobante PDF generado client-side (`kiosk-ticket-pdf.ts`, validar cabecera `%PDF-1.4` y texto) -> gestión en `QrOrdersPanel` -> liberación a KDS y cobro.
  - `TC-F6-03`: **Journey Reserva Pública y Puerta:** Cliente accede a `/reservar` -> selecciona fecha/zona con depósito -> agrega invitados (DNI/CE) -> sube comprobante JPG -> verifica cuenta regresiva y persistencia al recargar -> descarga pase PNG (1520×2320) y `.ics` -> Host/Admin aprueba en `/puerta` -> escaneo manual de QR -> check-in parcial/total -> consumo en mesa con descuento automático de crédito.
  - `TC-F6-04`: **Journey Evento y Entradas:** Admin crea evento y tarifas -> visita pública `/evento/:id` -> Host emite entrada paga en `CAJA-PUERTA` -> escaneo QR único y rechazo de segundo escaneo duplicado.
  - `TC-F6-05`: **Journey Turno Mozo y Consolidado:** Activar switch turno personal -> Mozo abre `/caja/mi-turno` -> cobro directo -> cierre -> Admin revisa `/caja/consolidated` y fuerza cierre de turno abandonado.
  - `TC-F6-06`: **Journey Inventario y Recetas:** Alta proveedor -> registro de compra -> verificación de stock actualizado -> registro de merma -> desactivación de estación Cocina en `/settings` y verificación de ocultamiento en carta/KDS.
  - `TC-F6-07`: **Journey Reportes, Auditoría y Errores de Red:** Descargar los 6 reportes en `.xlsx` y `.pdf` (validar apertura real y contenido no vacío); verificar tabs de `/usuarios/auditoria` y `/usuarios/anulaciones`; verificar expiración de sesión (401 -> redirección `/login?returnUrl=...`) y ruta 404.
  - `TC-F6-08`: **Smoke de Regresión Multi-navegador:** Correr flujo crítico de kiosco y reservas en Chromium y WebKit (emulación iPhone Safari, donde opera el público del bar).
- **Métricas de calidad (ISO 25023):** Tasa de éxito de journeys críticos (`100%`), errores de consola JS / excepciones no capturadas (`0`), peticiones HTTP 5xx durante journeys (`0`), validez de artefactos descargables PDF/XLSX/PNG/ICS (`100%`).
- **Criterios de aceptación:** Los 7 journeys completos pasan de forma determinista (2 corridas consecutivas sin flakiness), 0 errores de consola y todos los archivos generados son íntegros y legibles.
- **Evidencias requeridas:** Reporte Playwright HTML/JSON, traces de fallos, muestra de PDF/XLSX/PNG/ICS verificados en `qa-artifacts/f6/`, informe `docs/qa/fases/fase-06.md`.
- **Dependencias:** Fases 0, 3, 4 y 5.
- **Prioridad:** P0 (Crítica — valida el sistema real integrado).
- **Riesgos:** Polling cada 5–10 s puede generar waits inestables en E2E; mitigación: aserciones web-first de Playwright (`expect(locator).toBeVisible()`) y cero `sleep` arbitrarios.
- **Entregables:** Suite Playwright E2E reutilizable (lista para GitHub Actions), `docs/qa/fases/fase-06.md`, actualización de `matriz-trazabilidad.md`.
- **Estrategia de optimización de tokens:** La suite corre de forma autónoma en contenedor Playwright; la IA solo inspecciona el JSON resumido de specs fallidos y los errores puntuales de consola/red.

---

### Fase 7 — Accesibilidad (WCAG 2.2 AA), Experiencia de Usuario, Responsive y Pruebas Visuales

- **Objetivos:** Evaluar el cumplimiento práctico de WCAG 2.2 AA (combinando barrido automático y verificación manual guiada), la ergonomía operativa en condiciones reales de bar (Android, iPhone, tablets, escritorio y pantalla TV/KDS en tema oscuro y claro), y detectar regresiones visuales o roturas de maquetación mediante revisión visual real en navegador preservando estrictamente el sistema de diseño existente de JaranaBar.
- **Alcance:** Todas las vistas públicas (`/login`, `/kiosk`, `/reservar`, `/evento/:id`) y operativas (`/dashboard`, `/mesas`, `/servicio`, `/barra`, `/caja`, `/caja/pedidos`, `/puerta`, `/inventario`, `/reportes`, `/usuarios`, `/settings`), en **tema claro y tema oscuro**, y en **5 viewports**: `320×568` (móvil compacto), `390×844` (iPhone estándar), `768×1024` (tablet rail), `1280×800` (desktop), `1920×1080` (TV/KDS).
- **Herramientas:** Playwright + `@axe-core/playwright` (reglas `wcag2a`, `wcag2aa`, `wcag22aa`), Lighthouse CLI (accesibilidad + best practices + performance), Playwright visual snapshots (screenshots automatizados por viewport y tema), verificación de teclado/foco automatizada.
- **Metodología:**
  1. Barrido automatizado `axe-core` sobre las vistas clave en ambos temas (`claro` y `oscuro`) para detectar contraste insuficiente (≥4.5:1 texto normal, ≥3:1 texto grande/componentes UI), labels faltantes, roles ARIA inválidos y jerarquía de encabezados.
  2. Auditoría automatizada y guiada de **teclado y foco** (`HIP-13`): navegación `Tab`/`Shift+Tab`, atrapamiento de foco en los 12+ modales `.modal-overlay` y drawer móvil, cierre con `Escape`, restauración de foco y visibilidad de `:focus-visible`.
  3. Verificación de **targets táctiles** (WCAG 2.2 SC 2.5.8 ≥24×24 CSS px y objetivo operativo del sistema `--touch-target: 44px` en botones de PIN, comandas, barra y puerta).
  4. Barrido **responsive y visual**: detectar overflow horizontal (`scrollWidth > clientWidth`), textos cortados, solapamiento de barra inferior móvil/toasts/modales, tablas responsivas (`tabla-responsiva`) y legibilidad en `@media print` y `prefers-reduced-motion`.
  5. Evaluación heurística de UX (Nielsen) en flujos de alta presión: retroalimentación de estados de carga, doble clic en botones de cobro/envío, claridad de mensajes de error, dependencia de Google Fonts en entorno offline (`HIP-14`).
- **Casos de prueba:**
  - `TC-F7-01`: Escaneo `axe-core` (`wcag2a`, `wcag2aa`, `wcag22aa`) en las 15 pantallas principales × 2 temas (`claro`/`oscuro`).
  - `TC-F7-02` (**HIP-13**): Prueba de accesibilidad de modales y drawers (verificar `role="dialog"`, `aria-modal="true"`, cierre con `Escape`, focus trap y retorno de foco en `caja`, `inventario`, `mesas`, `settings`, `door`, `modal-pin-admin`, `panel-lateral`).
  - `TC-F7-03`: Prueba de contraste real en tokens CSS (`--color-*`) de tema claro y oscuro, incluyendo badges de estado (LIBRE/OCUPADA/LISTO/ALERTA) y botones deshabilitados.
  - `TC-F7-04`: Auditoría de targets táctiles (≥44 px en móvil/tablet) y prevención de auto-zoom iOS (`font-size >= 16px` en inputs) en `/login` (pad PIN), `/kiosk`, `/reservar`, `/caja/pedidos`, `/barra`, `/puerta`.
  - `TC-F7-05`: Matriz responsive sin overflow horizontal (`document.documentElement.scrollWidth <= window.innerWidth`) en 5 viewports (`320`, `390`, `768`, `1280`, `1920`) × vistas críticas + verificación de captura visual de anomalías.
  - `TC-F7-06`: Emulación de red offline / bloqueo de `fonts.googleapis.com` (verificar fallback tipográfico sin bloquear renderizado) y emulación `prefers-reduced-motion: reduce`.
  - `TC-F7-07`: Prueba de doble clic rápido en acciones críticas (`Cobrar`, `Enviar comanda`, `Crear reserva`, `Emitir entrada`) verificando bloqueo `busy`/disabled en UI.
- **Métricas de calidad (ISO 25023 / WCAG 2.2 AA):** Violaciones `axe-core` de impacto `Critical` y `Serious` (`0`), puntaje Lighthouse Accessibility (`>= 90` en rutas públicas y operativas), páginas con overflow horizontal (`0`), porcentaje de controles táctiles críticos `>= 44px` (`>= 95%`, 100% `>= 24px` WCAG 2.5.8).
- **Criterios de aceptación:** 0 violaciones WCAG 2.2 AA críticas/serias sin plan de remediación, 0 roturas de layout en 390/768/1280/1920 px, protección anti-doble-clic verificada en todas las acciones de cobro y envío.
- **Evidencias requeridas:** Reportes `axe-core` JSON, reportes Lighthouse, galería de capturas por viewport/tema en `qa-artifacts/f7/`, informe `docs/qa/fases/fase-07.md`.
- **Dependencias:** Fase 6.
- **Prioridad:** P1 (Alta — el sistema lo operan mozos/bartenders/hosts en movimiento y clientes públicos desde sus celulares).
- **Riesgos:** Evaluar demasiadas capturas con IA dispararía el consumo de tokens; mitigación: aserciones geométricas en Playwright (`scrollWidth`, bounding boxes, overlap detection) y revisión visual selectiva únicamente donde las aserciones o el usuario detecten anomalías.
- **Entregables:** `docs/qa/fases/fase-07.md`, suite reutilizable `a11y + responsive` en Playwright, actualización de trazabilidad.
- **Estrategia de optimización de tokens:** `axe-core`, Lighthouse y chequeos de geometría/overflow corren 100% por script; las capturas no se cargan a la IA salvo para diagnosticar un defecto ya detectado.

---

### Fase 8 — Desempeño (Carga/Estrés), Recuperación ante Fallos, Preparación para Producción y Dictamen Go/No-Go

- **Objetivos:** Validar el comportamiento del sistema bajo carga realista de una noche pico (viernes/sábado), comprobar resiliencia y recuperación ante fallos reales (caídas de BD/backend, respaldo/restauración, red inestable), completar el checklist de preparación para producción y emitir el dictamen final Go/No-Go + diseño de GitHub Actions.
- **Alcance:** Stack completo Docker Compose QA, base de datos PostgreSQL 16, volúmenes persistentes, endpoints de alto tráfico (KDS, polling mesas/servicio/kiosco, pedidos, cobros, puerta, reportes), scripts `apertura.ps1`/`apertura.sql`, observabilidad, logs y configuración de despliegue Valetec.
- **Herramientas:** `grafana/k6` (en contenedor Docker), `docker stats`, `pg_dump` / `pg_restore`, `pg_stat_activity` / `pg_stat_statements`, scripts de verificación de caos controlado (stop/restart de contenedores QA).
- **Metodología:**
  1. **Pruebas de carga realista (Perfil "Sábado Pico TAITA DISCO"):** Simular tráfico mixto concurrente durante 10 min:
     - 40 clientes públicos en Kiosco QR (polling menú/estado cada 5 s + pedidos) y 15 en `/reservar` + `/evento`.
     - 12 dispositivos de staff (4 mozos, 2 bartenders KDS, 2 cajeros, 2 hosts puerta, 2 admins) haciendo polling (6–10 s) + operaciones de escritura (comandas, cobros, check-in, escaneos).
  2. **Prueba de estrés / pico (Spike Test):** Escalar a 3× la carga pico (120 VUs en superficie pública + 25 VUs staff) durante 3 min para identificar el punto de quiebre (CPU, pool HikariCP, conexiones Postgres, memoria JVM, rate-limit maps `HIP-08b`).
  3. **Pruebas de recuperación ante fallos (Resiliencia):**
     - Reinicio controlado de `bar-backend` durante tráfico: verificar recuperación del pool de conexiones, tiempo de vuelta a `healthy`, persistencia de volúmenes (`/app/uploads`) e impacto en rate-limiters en memoria.
     - Reinicio de `bar-database`: verificar reconexión automática de HikariCP sin requerir reinicio manual del backend.
     - Simulacro completo de respaldo y restauración: `pg_dump -Fc` -> validar SHA-256 -> restaurar en BD limpia -> verificar integridad de filas, secuencias, correlativos y arranque funcional.
  4. **Checklist de Preparación para Producción (DevSecOps):** Revisar secretos, `.env`, CORS con dominio HTTPS Valetec, proxy HTTPS/HSTS/real-ip, límites de memoria/CPU Docker, rotación de logs Docker, healthcheck dedicado vs `/api/v1/categorias`, monitoreo, TZ `America/Lima`, política de backups automáticos y purga de comprobantes (7 días).
  5. **Consolidación Final:** Actualizar `matriz-trazabilidad.md`, generar `reporte-final-go-nogo.md` y entregar especificación de workflows `.github/workflows/` lista para activar.
- **Casos de prueba:**
  - `TC-F8-01`: Carga sostenida "Sábado Pico" (55 VUs mixtos, 10 min): latencia lecturas/polling p95 `<= 300 ms`, escrituras transaccionales (pedidos/cobros/check-in) p95 `<= 600 ms`, tasa de error no-429 `< 0.5%`.
  - `TC-F8-02`: Estrés / Pico (145 VUs, 3 min): observar degradación elegante sin OOMKill, sin fuga de conexiones HikariCP ni corrupción de estado; medir crecimiento de memoria de `LoginAttemptService` / `KioskRateLimitService` (`HIP-08b`).
  - `TC-F8-03`: Exportación pesada concurrente (`ReportExportController` XLSX/PDF sobre rango de 90 días con dataset poblado) mientras operan caja y KDS: no debe superar timeout Nginx (60 s) ni bloquear transacciones POS.
  - `TC-F8-04`: Resiliencia ante reinicio de `bar-backend` y `bar-database`: recuperación automática en `<= 45 s`, integridad de imágenes en `bar_v4_uploads` y cero transacciones parcialmente comprometidas.
  - `TC-F8-05`: Simulacro de backup/restore (`pg_dump -Fc` + `pg_restore` + verificación de conteos y correlativos `receipt_series_counters`) y validación de `RTO <= 15 min` / `RPO` definido.
  - `TC-F8-06`: Auditoría de Preparación para Producción (checklist de 20 puntos: `.env`, `prod` profile, `X-Forwarded-Proto`/`X-Forwarded-For`, límites de recursos Docker, rotación de logs `json-file max-size`, TZ `America/Lima`, backups, runbook de contingencia).
- **Métricas de calidad (ISO 25023):** Latencia p95 lectura (`<= 300 ms`), p95 escritura (`<= 600 ms`), p99 (`<= 1,500 ms`), tasa de errores 5xx bajo carga pico (`0%`), consumo RAM backend (`<= 75%` de límite asignado sin tendencia creciente tipo leak), tiempo de recuperación tras reinicio (`<= 45 s`), integridad de restore (`100%`).
- **Criterios de aceptación:** Sin OOM, sin saturación irreversible del pool DB, backup/restore verificado con evidencia, checklist de producción completo y dictamen Go/No-Go fundamentado al 100% en evidencia de Fases 0–8.
- **Evidencias requeridas:** Resúmenes k6 JSON, métricas `docker stats`, logs de recuperación y restore en `qa-artifacts/f8/`, `docs/qa/fases/fase-08.md` y `docs/qa/reporte-final-go-nogo.md`.
- **Dependencias:** Fases 0 a 7.
- **Prioridad:** P0 (Crítica — puerta final hacia producción).
- **Riesgos:** Las latencias absolutas medidas en Windows Docker Desktop difieren del servidor Linux de Valetec; mitigación: documentar la corrida local como **línea base de cuellos de botella** y exigir una corrida final de validación en el servidor staging Linux previo al Go-Live.
- **Entregables:** `docs/qa/fases/fase-08.md`, scripts k6 reutilizables, `docs/qa/reporte-final-go-nogo.md`, diseño de workflows de GitHub Actions (`ci-pr.yml`, `qa-nightly.yml`, `qa-release.yml`).
- **Estrategia de optimización de tokens:** k6 exporta resumen numérico compacto (`--summary-export`); solo las métricas agregadas (p50/p95/p99, error rate, VUs, `docker stats` pico) se cargan en contexto para el dictamen final.

---

## 6. Matriz de Trazabilidad Maestra (Línea Base Inicial)

> Todos los módulos inician en estado `NO_EVALUADA`. Esta matriz se mantendrá viva en `docs/qa/matriz-trazabilidad.md` durante la ejecución.

| ID | Módulo / Funcionalidad | Componentes reales (Backend / Frontend) | Reglas de negocio e invariantes críticas | Calidad ISO 25010:2023 / Normas | Casos de prueba | Fases | Estado inicial |
|---|---|---|---|---|---|---|---|
| **M01** | Autenticación, Usuarios y Roles | `AuthController`, `UsuarioController`, `RolController`, `JwtService`, `PinLookup`, `LoginAttemptService` · `/login`, `/usuarios` | Hash BCrypt/HMAC-PIN; bloqueo 5 intentos/15 min; no desactivar último `ADMIN`; no asignar `ROLE_CAJERO`; revocación inmediata en DB; `modulosPermitidos` vs backend (`HIP-08`). | Seguridad, Fiabilidad, Capacidad de interacción · ASVS V2/V4, OWASP A01/A07 | `TC-F1-03`, `TC-F3-12`, `TC-F4-09`, `TC-F5-01..04`, `TC-F6-01`, `TC-F7-04` | F1, F3, F4, F5, F6, F7 | `NO_EVALUADA` |
| **M02** | Mesas y Sesiones de Mesa | `MesaController`, `TableSessionController`, `MesaService`, `TableSessionService` · `/mesas`, `/servicio` | Transiciones `LIBRE`/`OCUPADA`/`PIDIENDO_CUENTA`; propiedad de mozo; bloqueo de liberación con KDS/QR pendientes; traslado/fusión sin deadlock; no operar mesa con sesión activa (`HIP-06`). | Adecuación funcional, Fiabilidad, Capacidad de interacción | `TC-F2-05`, `TC-F3-06`, `TC-F4-02`, `TC-F4-06`, `TC-F6-01`, `TC-F7-02/05` | F2, F3, F4, F6, F7 | `NO_EVALUADA` |
| **M03** | Pedidos, Comandas y KDS Barra/Cocina | `PedidoController`, `PedidoService` · `/caja/pedidos`, `/barra`, `/servicio` | Bloqueo si caja cerrada (`HIP-02`); descuento de stock/recetas al crear; flujo FIFO `HOLD->PENDIENTE->EN_PREPARACION->LISTO->RECOGIDO->ENTREGADO`; anulación con PIN Admin y stock (`HIP-09a/b`); switch Cocina. | Adecuación funcional, Eficiencia, Fiabilidad, Interacción · WCAG 2.2 | `TC-F2-06`, `TC-F3-02/06/10`, `TC-F4-01`, `TC-F6-01/06`, `TC-F7-04/05`, `TC-F8-01` | F2, F3, F4, F6, F7, F8 | `NO_EVALUADA` |
| **M04** | Kiosco QR Público y Pagos QR | `PublicKioskController`, `QrOrderController`, `PublicKioskService`, `QrOrderWorkflowService` · `/m/:t`, `/kiosk/s/:t`, `QrOrdersPanel` | Sesión compartida por QR; reserva inmediata de stock en `HOLD`; código de operación único; comprobante imagen seguro; crédito consumible 100% (`HIP-03a`); rate-limit (`HIP-08c`); PDF client-side; sin chrome staff (`HIP-12`). | Funcional, Seguridad, Fiabilidad, Interacción · OWASP A01/A04, WCAG 2.2 | `TC-F3-03/12`, `TC-F4-01/02/07`, `TC-F5-02/04/06`, `TC-F6-02/08`, `TC-F7-01/04/05`, `TC-F8-01` | F3, F4, F5, F6, F7, F8 | `NO_EVALUADA` |
| **M05** | POS, Ventas y Comprobantes | `VentaController`, `VentaService`, `ComprobanteFactory`, `ReceiptSeriesCounterService` · `/caja`, `/caja/comprobantes` | IGV 18% exacto `BigDecimal`; Boleta `>=S/700` exige DNI+nombre; Factura RUC 11 dígitos; pagos mixtos exactos; correlativos únicos sin colisión (`HIP-06c`); anulación segura y límite de turno (`HIP-03b`, `HIP-04`). | Funcional, Seguridad operacional, Fiabilidad · ASVS V11 | `TC-F2-04/05`, `TC-F3-03/04/09`, `TC-F4-03/04/09`, `TC-F5-01/05`, `TC-F6-01`, `TC-F7-02/07`, `TC-F8-01` | F2, F3, F4, F5, F6, F7, F8 | `NO_EVALUADA` |
| **M06** | Multicaja y Turnos de Caja | `CajaController`, `CashRegisterController`, `TurnoCajaService`, `CashOpeningService`, `ShiftAutoCloseService` · `/caja/turnos`, `/caja/consolidated` | 1 turno físico/usuario y /caja; apertura por denominaciones y tolerancia con PIN; arqueo ciego sin filtrar totales a no-admin; auto-cierre 06:00 Lima; `CAJA-PUERTA` vs salón (`HIP-09e`); `CAJA-DIGITAL` (`HIP-02`). | Funcional, Seguridad operacional, Fiabilidad, Seguridad | `TC-F3-02/07/08/09`, `TC-F4-04`, `TC-F5-01/08`, `TC-F6-01/05`, `TC-F7-02`, `TC-F8-01` | F3, F4, F5, F6, F7, F8 | `NO_EVALUADA` |
| **M07** | Turnos Personales de Mozo y Rendiciones | `WaiterShiftController`, `WaiterShiftService`, `WaiterShiftClosingService`, `WaiterHandoverService` · `/caja/mi-turno` | Apertura personal `COBRO-DIRECTO`; entrega de sencillo (`openingFloat`) y cuadre contable al cerrar/rendir (`HIP-01`); cierre forzado Admin; aislamiento de rendiciones. | Funcional, Seguridad operacional, Fiabilidad | `TC-F2-03`, `TC-F3-01/12`, `TC-F4-04`, `TC-F5-01/02`, `TC-F6-05` | F2, F3, F4, F5, F6 | `NO_EVALUADA` |
| **M08** | Inventario, Recetas, Compras, Mermas y Proveedores | `ProductoController`, `CategoriaController`, `CompraController`, `ProveedorController`, `Producto` · `/inventario/:seccion` | Stock dinámico por `receta_insumos` (5 ml/100 g); prohibido stock negativo; `soloInsumo` oculto al público (`HIP-08`); no duplicar facturas por proveedor; umbral stock bajo consistente (`HIP-09f`). | Funcional, Fiabilidad, Eficiencia, Seguridad | `TC-F2-04/06`, `TC-F3-06/07/10`, `TC-F4-01/09`, `TC-F5-01`, `TC-F6-06`, `TC-F7-02` | F2, F3, F4, F5, F6, F7 | `NO_EVALUADA` |
| **M09** | Eventos, Tarifas y Control de Puerta | `BarEventController`, `PublicEventController`, `DoorControlController`, `EventAndTicketService` · `/evento/:id`, `/puerta` | Aforo físico máximo `maxCapacity` sin contradicción con reservas (`HIP-05`); cuota por tarifa; cortesías solo `ADMIN` + DNI; escaneo QR único atómico; override puerta con `X-Door-Reason` auditado; cámara QR + fallback. | Seguridad operacional, Fiabilidad, Compatibilidad, Interacción | `TC-F3-05/08`, `TC-F4-05`, `TC-F5-01/08`, `TC-F6-04`, `TC-F7-01/04`, `TC-F8-01` | F3, F4, F5, F6, F7, F8 | `NO_EVALUADA` |
| **M10** | Reservas Públicas, Adelantos y Webhooks | `PublicReservationController`, `ReservationConfigController`, `PaymentWebhookController`, `ReservationService`, `ReservationPayments` · `/reservar`, `/settings/reservations` | Horarios/cutoffs `America/Lima` (`HIP-10`); 1 reserva/teléfono/día; sin solape ±120 min; hold/expiración/no-show; aprobación vs depósito (`HIP-09c`); cancelación en `PENDING_PAYMENT` (`HIP-09d`); HMAC webhook solo dev/test; purga comprobantes 7d; pase PNG + `.ics`. | Funcional, Seguridad, Fiabilidad, Compatibilidad, Interacción · WCAG 2.2 | `TC-F2-02/06`, `TC-F3-03/05/07/08`, `TC-F4-07/08/09`, `TC-F5-04/06/08`, `TC-F6-03/08`, `TC-F7-01/04/05`, `TC-F8-01` | F2, F3, F4, F5, F6, F7, F8 | `NO_EVALUADA` |
| **M11** | Reportes, Exportaciones y Auditoría | `ReportController`, `ReportExportController`, `AuditoriaController`, `CashAuditEventController` · `/dashboard`, `/reportes`, `/usuarios/auditoria` | Consistencia JSON vs XLSX vs PDF; rango máx. 92d consolidado; protección contra Formula Injection en XLSX; solo `ADMIN`; trazabilidad de accesos, anulaciones, caja y puerta. | Funcional, Eficiencia, Seguridad, Compatibilidad · OWASP A03/A09 | `TC-F2-06`, `TC-F3-07/08/11`, `TC-F5-01/05/08`, `TC-F6-07`, `TC-F8-03` | F2, F3, F5, F6, F8 | `NO_EVALUADA` |
| **M12** | Perfil Negocio, Archivos, Config e Infraestructura | `BusinessProfileController`, `StoredFileController`, `DevResetController`, `FileStorageService`, Docker, Nginx, Flyway, Scripts · `/settings` | Validación magic-bytes/MIME/3 MB/path-traversal; `prod` sin `DevReset` ni demo; Flyway vs `ReservationSchemaUpdater` (`HIP-07`); headers Nginx y proxy `X-Forwarded-*` (`HIP-12`); backups, resiliencia y recursos Docker. | Seguridad, Flexibilidad, Mantenibilidad, Fiabilidad · ASVS V12/V14 | `TC-F0-01..06`, `TC-F1-01..06`, `TC-F2-01..04`, `TC-F5-06/07/08/09`, `TC-F7-06`, `TC-F8-02/04/05/06` | F0, F1, F2, F5, F7, F8 | `NO_EVALUADA` |

---

## 7. Propuestas de Mejora y Cuestionamientos Técnicos al Alcance

En uso de la libertad técnica solicitada, el equipo multidisciplinario plantea **5 recomendaciones y cuestionamientos fundamentados** para su consideración antes de iniciar la Fase 0:

1. **Secuencia orientada a alto riesgo (Validar errores silenciosos antes de E2E/Carga):**  
   Los hallazgos preliminares `HIP-01` a `HIP-05` (cuadre de fondo de mozo, `anyShiftOpen()` con `CAJA-DIGITAL`, crédito consumible 100%, anulación retroactiva `CAJA-DIGITAL` y contradicción de aforo) tienen potencial de bloquear el Go-Live. Recomendamos ejecutar **Fases 0 -> 1 -> 2 -> 3** primero; si se confirman defectos `S0/S1`, conviene abrir un **lote de remediación focalizada** antes de invertir tiempo en estabilizar pruebas E2E (Fase 6) o de carga (Fase 8) sobre flujos que cambiarán.
2. **Aislamiento de la auditoría y ubicación de pruebas/reportes nuevos:**  
   Dado que durante la auditoría no se debe modificar código de producción ni tocar la BD real, proponemos crear una **rama dedicada `qa/pre-prod-audit`** al iniciar la ejecución:
   - Los reportes Markdown y matrices se persisten en `docs/qa/` (versionables y livianos).
   - Las suites nuevas (JUnit/Vitest/Playwright/k6) se guardan en rutas estándar listas para CI, sin tocar código fuente bajo `src/main` ni `frontend/src/app` (excepto `*.spec.ts` si usted autoriza incorporar tests unitarios directamente al proyecto).
   - Alternativamente, si prefiere **cero archivos nuevos en el repo** durante la auditoría, podemos alojar los reportes y scripts temporales fuera de Git hasta la fase de remediación.
3. **Cuestionamiento a la coexistencia de Flyway + `ReservationSchemaUpdater`:**  
   Hoy `prod` activa `spring.flyway.enabled=true` y `ddl-auto=validate`, pero `ReservationSchemaUpdater` sigue ejecutando ~40 sentencias `ALTER TABLE` al arranque. En Fase 2 recomendamos tratar esto como un hallazgo arquitectónico prioritario: en producción, todo DDL debe vivir exclusivamente en migraciones Flyway versionadas (`V2__...`) y el usuario DB de la aplicación no debería requerir privilegios `ALTER`/`DROP`.
4. **Calibración realista de Pruebas de Carga (Host Windows vs. Servidor Valetec Linux):**  
   Ejecutar k6 contra Docker Desktop en Windows sirve excelentemente para detectar **problemas estructurales** (consultas N+1, falta de índices, contención de locks, leaks de memoria, timeouts de Nginx), pero **no** sustituye la medición de SLA finales sobre el hardware Linux real de Valetec (donde además estará el proxy TLS externo). Proponemos usar la Fase 8 en local como *gate estructural* y correr los mismos scripts k6 durante 5 minutos en staging Linux antes del lanzamiento.
5. **Incorporación de 4 tipos de prueba adicionales justificados por el diagnóstico:**  
   Además de los 13 tipos solicitados, el plan incorpora formalmente: (a) **Pruebas de migración y consistencia de esquema** (Flyway + `apertura.sql`), (b) **Pruebas de zona horaria / cambio de medianoche** (`UTC` vs `America/Lima` y cierre 06:00), (c) **Pruebas de reconciliación contable integral** (JSON vs XLSX vs PDF vs arqueo), y (d) **Pruebas de integridad de documentos generados** (PDF manual, PNG 1520×2320, `.ics`, XLSX con protección contra Formula Injection).

---

## 8. Decisiones Requeridas del Usuario para Aprobar e Iniciar Ejecución

Antes de pasar a la ejecución de la Fase 0, confirme por favor:

1. **Aprobación del Plan y alcance de las 9 fases** (o ajustes de prioridad/exclusiones).
2. **Modalidad de ejecución ante hallazgos S0/S1:** ¿Prefiere **(A) Auditoría completa de Fases 0–8 de corrido** (reporte único integral antes de corregir nada) o **(B) Auditoría con punto de control tras Fase 3–5** para corregir bloqueantes S0/S1 antes de correr E2E, Visual y Carga?
3. **Ubicación de entregables Markdown y nuevas pruebas automatizadas:** ¿Confirmamos crear la estructura `docs/qa/` (y carpeta `qa-artifacts/` en `.gitignore`) en una rama dedicada `qa/pre-prod-audit`, o prefiere mantener el repositorio completamente intacto durante la auditoría?
4. **Parámetros de negocio a confirmar para criterios de aceptación:**
   - **Capacidad pico objetivo** del local (para calibrar k6 en Fase 8: el plan asume por defecto 22 mesas según `apertura.sql`, ~40–60 clientes concurrentes y 12 operadores de staff).
   - **Navegadores/dispositivos prioritarios** en el bar (ej. tablets Android en barra/caja, iPhones/Android en clientes QR, monitor 1080p en KDS).
   - **Infraestructura de despliegue en Valetec:** ¿Habrá Caddy o Nginx en el host terminando HTTPS delante de `bar-frontend:9181`? (clave para validar `X-Forwarded-For`, `X-Forwarded-Proto` y HSTS en Fases 5 y 8).
