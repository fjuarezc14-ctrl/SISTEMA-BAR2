# Auditoría técnica de BAR-V4

7 de diciembre de 2026 · Copia local sobre `e92d263` · Spring Boot y Angular

El build de producción terminó correctamente. Pasaron las 50 pruebas de Angular y las 32 unitarias del backend. El arranque con PostgreSQL y las garantías de concurrencia entre transacciones quedan pendientes de verificación. No se hizo commit ni push.

## Hallazgos

| Severidad | Hallazgo | Corrección y evidencia |
|---|---|---|
| Crítico | Ningún hallazgo confirmado con esta severidad en los flujos revisados. | La cobertura alcanzada incluye revisión estática, servicios con repositorios simulados y componentes Angular. |
| Alto | Las acciones de mesa y sesión carecían de comprobaciones uniformes de titularidad. El acceso al archivo de un voucher dependía únicamente del rol. | El backend coteja al operador con el responsable y conserva al mozo que abrió una mesa vacía. Las pruebas unitarias cubren cierre ajeno, mesa abierta sin comanda y cobro ajeno. Quedaron escritas aserciones HTTP para el voucher y el cierre tras reasignación. |
| Alto | El pase público de una reserva entregaba datos de los asistentes a partir de su código corto. Los PIN de empleados estaban en texto claro en la tabla de usuarios. | El pase público exige el token aleatorio. Puerta conserva la búsqueda autenticada por código. El PIN usa un índice HMAC con clave. La migración transaccional borra el PIN antiguo de cada fila al guardar su índice. Pruebas unitarias cubren las búsquedas de reserva, la semilla y la migración simulada. |
| Alto | Repetir una compra podía incrementar dos veces el stock. Editar el catálogo podía sobrescribir existencias modificadas por otra operación. | La recepción bloquea al proveedor y comprueba tipo y número de comprobante. La edición de catálogo omite stock y disponibilidad. Hay regresiones de compra repetida, merma excesiva, activación sin stock y conservación del stock vigente al editar. |
| Alto | Varias tarifas podían comprometer más entradas que plazas del evento. El personal de puerta podía abrir una caja de salón. | La emisión considera asistentes y entradas válidas de todas las tarifas. El acceso del host a la apertura y su consulta previa queda limitado a CAJA-PUERTA. La preventa sin plazas y la consulta de caja ajena tienen pruebas unitarias. |
| Medio | El KDS requería dos acciones para despachar una bebida directa, permitía retroceder estados y podía mostrar otra vez un ítem entregado al recibir una lectura atrasada. | El ítem conserva su regla de preparación al pedirlo. Las transiciones se validan en el servidor. La cola conserva los ítems listos hasta entregarlos. Pruebas de servicio y componente cubren una cerveza y un cóctel en la misma comanda, el clic de despacho y la lectura atrasada. |
| Medio | La reserva web podía recuperar mesas de una consulta anterior, retener una mesa demasiado pequeña y truncar el nombre del titular al primer carácter. | El formulario cancela la consulta anterior, descarta la selección que pierde vigencia e informa de errores de disponibilidad. Tres regresiones cubren estos casos. |
| Medio | El catálogo público entregaba costos y umbrales internos. Algunos importes admitían fracciones inferiores al céntimo. | La respuesta pública limita los campos. Los DTO verifican la precisión monetaria. Las pruebas de caja cubren el reparto exacto, una diferencia de S/ 0,01, el segundo intento de cobro y el rechazo del cobro POS de una orden QR. |
| Bajo | El build informa de dos dependencias CommonJS, `qrcode` y `dijkstrajs`. | El build de producción pasó con ambos avisos de optimización. |

## Verificación

| Comprobación | Resultado local |
|---|---|
| `npm run build` | Correcto |
| `npm test -- --watch=false` | 50/50 en 11 archivos |
| Unitarias Maven de configuración y servicios | 32/32 en 7 clases. Cero fallos, errores u omisiones |
| `git diff --check` | Correcto |
| `docker compose config --quiet` | Correcto |
| Maven con contexto Spring y PostgreSQL | 33 errores de inicialización. La conexión a PostgreSQL fue denegada antes de ejecutar las aserciones |
| Docker Desktop | Cliente disponible. Acceso denegado al motor mediante la tubería de Windows |

Las regresiones de caja también cubren el cierre en S/ 0 con fondo de S/ 10, el faltante resultante y la apertura de un solo turno personal al cobrar dos veces como administrador sin caja física. El primer cobro válido de la prueba de pago mixto registra S/ 4,01 en efectivo y S/ 5,99 en Yape.

## Pendiente de integración y E2E

1. Arrancar en una base de prueba vacía y en una copia de una base anterior. Verificar la semilla, la actualización de CHECK, la migración de PIN, un segundo arranque, el login por PIN y la autorización con PIN en caja. Definir una clave Base64 estable de al menos 32 bytes en `PIN_PEPPER`. Si ya se inicializó usando el valor por defecto, conservar la clave original al rotar `JWT_SECRET`. Un cambio de clave de PIN requiere restablecer los PIN o planificar la migración correspondiente.
2. Ejecutar en PostgreSQL las suites de flujo del bar (13 casos), kiosco y sesiones (3), multicaja (11), reportes (3), reservas y puerta (2), y arranque de la aplicación (1).
3. Con dos sesiones independientes, disputar la última unidad entre un POS y un QR, repetir la misma factura, disputar el mismo cobro y cerrar el turno durante un pago. Verificar stock final, un único comprobante y el saldo del turno después de confirmar las transacciones.
4. Validar la denegación HTTP del voucher y del cierre al antiguo mozo tras reasignar la mesa. En puerta, escanear el mismo ticket desde dos dispositivos, disputar la última plaza y completar una reserva con ingresos parciales.
5. Verificar en navegador real las cuatro pantallas operativas de caja, turno, inventario y KDS en móvil y escritorio, en ambos temas, además del pase público de reserva. Las pruebas de componentes ejercitaron las interacciones en un DOM de pruebas.

## Archivos cambiados

Rutas relativas a la raíz del repositorio. La lista incluye los archivos modificados durante la auditoría y este informe.

### Modificados (57)

- `.env.example`
- `backend/src/main/java/com/percy/cursos/config/InitialBarData.java`
- `backend/src/main/java/com/percy/cursos/controller/AuthController.java`
- `backend/src/main/java/com/percy/cursos/controller/CajaController.java`
- `backend/src/main/java/com/percy/cursos/controller/MesaController.java`
- `backend/src/main/java/com/percy/cursos/controller/PedidoController.java`
- `backend/src/main/java/com/percy/cursos/controller/ProductoController.java`
- `backend/src/main/java/com/percy/cursos/controller/PublicKioskController.java`
- `backend/src/main/java/com/percy/cursos/controller/PublicReservationController.java`
- `backend/src/main/java/com/percy/cursos/controller/StoredFileController.java`
- `backend/src/main/java/com/percy/cursos/dto/CobrarVentaRequest.java`
- `backend/src/main/java/com/percy/cursos/dto/CrearPedidoRequest.java`
- `backend/src/main/java/com/percy/cursos/dto/ItemCompraRequest.java`
- `backend/src/main/java/com/percy/cursos/dto/ItemPagoRequest.java`
- `backend/src/main/java/com/percy/cursos/dto/ProductoDTO.java`
- `backend/src/main/java/com/percy/cursos/dto/PublicKioskOrderRequest.java`
- `backend/src/main/java/com/percy/cursos/dto/RegistrarCompraRequest.java`
- `backend/src/main/java/com/percy/cursos/model/DetallePedido.java`
- `backend/src/main/java/com/percy/cursos/model/Mesa.java`
- `backend/src/main/java/com/percy/cursos/model/Pedido.java`
- `backend/src/main/java/com/percy/cursos/model/Usuario.java`
- `backend/src/main/java/com/percy/cursos/repository/BarEventRepository.java`
- `backend/src/main/java/com/percy/cursos/repository/CompraRepository.java`
- `backend/src/main/java/com/percy/cursos/repository/DetallePedidoRepository.java`
- `backend/src/main/java/com/percy/cursos/repository/IssuedTicketRepository.java`
- `backend/src/main/java/com/percy/cursos/repository/ProveedorRepository.java`
- `backend/src/main/java/com/percy/cursos/repository/QrOrderPaymentRepository.java`
- `backend/src/main/java/com/percy/cursos/repository/UsuarioRepository.java`
- `backend/src/main/java/com/percy/cursos/service/CompraService.java`
- `backend/src/main/java/com/percy/cursos/service/EventAndTicketService.java`
- `backend/src/main/java/com/percy/cursos/service/MesaService.java`
- `backend/src/main/java/com/percy/cursos/service/PedidoService.java`
- `backend/src/main/java/com/percy/cursos/service/ProductoService.java`
- `backend/src/main/java/com/percy/cursos/service/PublicKioskService.java`
- `backend/src/main/java/com/percy/cursos/service/QrOrderWorkflowService.java`
- `backend/src/main/java/com/percy/cursos/service/ReservationService.java`
- `backend/src/main/java/com/percy/cursos/service/TableSessionService.java`
- `backend/src/main/java/com/percy/cursos/service/TurnoCajaService.java`
- `backend/src/main/java/com/percy/cursos/service/UsuarioService.java`
- `backend/src/main/java/com/percy/cursos/service/VentaService.java`
- `backend/src/main/resources/application.properties`
- `backend/src/test/java/com/percy/cursos/config/InitialBarDataTest.java`
- `backend/src/test/java/com/percy/cursos/integration/JaranaBarFlujoE2ETest.java`
- `backend/src/test/java/com/percy/cursos/integration/KioskQrAndTableSessionIntegrationTest.java`
- `backend/src/test/java/com/percy/cursos/integration/MultiCashRegisterIntegrationTest.java`
- `backend/src/test/java/com/percy/cursos/integration/ReservationsAndDoorIntegrationTest.java`
- `backend/src/test/java/com/percy/cursos/service/PedidoPreparationTest.java`
- `backend/src/test/java/com/percy/cursos/service/PersonalCheckoutTest.java`
- `docker-compose.yml`
- `frontend/nginx.conf`
- `frontend/src/app/pages/barra/barra.html`
- `frontend/src/app/pages/barra/barra.ts`
- `frontend/src/app/pages/inventario/inventario.spec.ts`
- `frontend/src/app/pages/inventario/inventario.ts`
- `frontend/src/app/pages/reserve/reserve.html`
- `frontend/src/app/pages/reserve/reserve.ts`
- `frontend/src/app/services/reservation-door.service.ts`

### Nuevos (8)

- `AUDITORIA-TECNICA.md`
- `backend/src/main/java/com/percy/cursos/config/LegacyPinMigration.java`
- `backend/src/main/java/com/percy/cursos/security/PinLookup.java`
- `backend/src/main/java/com/percy/cursos/service/WaiterOwnership.java`
- `backend/src/test/java/com/percy/cursos/config/LegacyPinMigrationTest.java`
- `backend/src/test/java/com/percy/cursos/service/OperationalRulesTest.java`
- `frontend/src/app/pages/barra/barra.spec.ts`
- `frontend/src/app/pages/reserve/reserve.spec.ts`
