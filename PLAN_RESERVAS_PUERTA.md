# JaranaBar · Plan de implementación de reservas y puerta

**Estado** · Propuesta para revisión previa a la implementación. Alcance en Angular, Spring Boot y PostgreSQL 16.

El cliente tendrá cinco minutos para enviar la reserva y otros cinco para guardar su pase. La selección de zona durante el formulario deja las mesas disponibles para todos. El servidor asigna la mesa al procesar el envío completo y válido.

## 1. Decisiones de negocio propuestas

| Situación | Resultado para el cliente |
|---|---|
| Abre el formulario de reserva nueva | Comienza el primer contador en 05:00. Cambiar de paso, día o zona mantiene el plazo. |
| Vence antes de enviar | Se limpia el borrador y se vuelve al inicio de reservas con «Se acabó el tiempo para reservar» y «Volver a empezar». |
| Envía antes del límite y la respuesta tarda | Se espera el resultado del envío. Se evita un segundo envío y se muestra «Estamos verificando tu reserva». |
| El servidor confirma | Se muestra el pase y empieza un nuevo plazo completo de 05:00, aunque quedara un segundo del anterior. |
| La solicitud requiere aprobación | Se muestra «Por confirmar» con código de consulta. El comprobante debe indicar que falta aprobación. Puerta valida el estado vigente antes de permitir ingreso. |
| Inicia correctamente la descarga | Se detiene el segundo contador, se conserva el pase y se permite volver a descargar. Si falla la generación, se ofrece reintentar. |
| Vence el plazo del pase sin descarga | Se ocultan pase y QR. Se conserva la reserva y se ofrece «Recuperar por WhatsApp» y «Consultar con código y teléfono». |
| Dos personas piden la misma mesa específica | La primera que logra confirmar en el servidor obtiene la mesa. La segunda recibe un conflicto y puede elegir otra opción. |
| Dos personas piden la misma zona | Se busca otra mesa válida dentro de esa zona. Si ambas caben, ambas pueden reservar. Si queda una sola opción, gana una sola solicitud. |

**Supuestos para revisar**

- Usar los dos periodos independientes de la propuesta más reciente. El reloj mide la sesión de la página. La hora límite de llegada y la liberación por inasistencia se rigen por la política del local.
- Mantener la selección pública por zona que se ve en el formulario actual. El backend acepta mesas explícitas y Puerta puede asignarlas. Añadir un selector público de mesa exacta sería una ampliación que requiere decidir si el bar quiere ofrecer esa opción.
- Interpretar «completo» según las validaciones vigentes, con un titular y los campos obligatorios. Se puede completar la lista de acompañantes después. Exigir todos los nombres desde el inicio cambiaría esa regla.
- Mantener el tratamiento actual de solicitudes pendientes. Una solicitud pendiente puede tener mesas propuestas y la asignación se verifica al aprobar. La prioridad de ocupación corresponde a reservas confirmadas. Si se quiere garantizar prioridad desde la solicitud pendiente, habrá que definir cuánto tiempo se guarda la mesa y cómo se libera al rechazar o vencer.
- Configurar WhatsApp desde Administración. Retirar Cajero para nuevas asignaciones y conservar las cuentas históricas y sus permisos durante esta etapa.

## 2. Orden de trabajo

### Fase 1 · Comprobar la interfaz de partida y definir el diseño

- [ ] Registrar el aspecto inicial de los tres pasos, consulta, pase, Puerta y personal con datos ficticios. Revisar 360 px de ancho, 390 × 844 y 1280 × 800 en claro y oscuro.
- [ ] En la pantalla actual de escritorio, la cabecera y las reglas ocupan cerca de 440 px antes del formulario. Compactar ese bloque, agrupar las condiciones de ingreso y evitar repetir los horarios en cada sección. Mantener logotipo, tipografía y acentos cálidos de JaranaBar.
- [ ] Integrar el reloj junto al progreso. En móvil, reservar una fila compacta que siga visible al desplazarse y al abrir el teclado. Usar dígitos de ancho fijo, aviso textual al último minuto y foco visible. Anunciar los hitos al lector de pantalla.
- [ ] Preparar una vista de pase con una sola acción destacada, «Descargar mi pase». Poner calendario, compartir e imprimir en un grupo secundario. Mantener edición de invitados y cancelación claramente separadas de la descarga.

### Fase 2 · Asegurar la asignación concurrente

Archivos principales en `backend/src/main/java/com/percy/cursos/` · `service/ReservationService.java`, `repository/MesaRepository.java`, `repository/ReservationRepository.java` y `controller/PublicReservationController.java`.

- [ ] Conservar la transacción de creación y validar datos completos, fecha, horario, titular, teléfono, aforo, zona y bloqueos antes de competir por mesas. Resolver la zona efectiva cuando se reciban IDs explícitos.
- [ ] Reutilizar el bloqueo de fila de `lockForReservation` y la consulta de solapamientos que ya existen. Unificar el orden de adquisición por ID ascendente, sin duplicados, para peticiones explícitas, automáticas, aprobaciones y reasignaciones. Revisar también la ocupación al registrar ingresos.
- [ ] En asignación automática, determinar el conjunto candidato de la zona, bloquear en orden estable y volver a consultar disponibilidad bajo bloqueo. Aplicar la preferencia por capacidad después de ordenar los bloqueos. Evitar adquirir una mesa de ID menor después de otra mayor en la misma transacción. Medir la espera para zonas concurridas.
- [ ] Respetar la ventana actual de ±120 minutos inclusive y comprobar mesa principal y mesas combinadas. Confirmar todas las mesas del grupo en una sola transacción. Si falta capacidad, revertir el conjunto.
- [ ] Retornar HTTP 201 para la creación y 409 por falta de disponibilidad tras la revalidación. Una operación simultánea puede esperar al cierre de la primera transacción. Diferenciar este conflicto de teléfono duplicado, día cerrado y otras reglas mediante un código de error estable.
- [ ] En Angular, al perder disponibilidad, actualizar las opciones, conservar los datos y el tiempo restante y mostrar «Se acaba de ocupar la última mesa de esta zona. Elige otra zona o fecha». Si se pierde la respuesta, orientar a consulta antes de repetir el envío.

### Fase 3 · Temporizadores y recuperación

Archivos en `frontend/src/app/` · `pages/reserve/reserve.{ts,html,css}`, `models/reservation-door.model.ts` y `services/reservation-door.service.ts`.

- [ ] Distinguir formulario, envío en curso, pase, descarga iniciada, expiración y consulta. Usar una fecha límite absoluta por etapa y recalcular el tiempo al volver a la pestaña. Detener el reloj anterior al cambiar de estado y limpiar recursos al destruir el componente.
- [ ] Conservar el vencimiento por pestaña en `sessionStorage` para evitar que recargar reinicie el reloj. Guardar solo etapa, plazo y referencia mínima necesaria. Después de recargar una confirmación, permitir recuperar mediante código y teléfono. Limpiar datos de contacto, invitados, errores y selección al salir del formulario.
- [ ] Aplicar el plazo de descarga al mostrar un pase nuevo o recuperado. Al expirar, retirar el token de la URL con reemplazo del historial, limpiar el QR y evitar que una respuesta tardía vuelva a mostrarlo. Mantener disponible la consulta independiente desde «Ver mi reserva».
- [ ] Después de expirar mostrar «Tu reserva sigue confirmada. Si necesitas el pase, escríbenos o consulta con tu código y teléfono». Adaptar el texto si está pendiente. Mostrar el código de referencia y permitir copiarlo.
- [ ] Añadir `whatsappContactPhone` opcional a `ReservationPolicy`, `ReservationSchemaUpdater`, `ReservationConfigDto`, `ReservationConfigController` y `PublicReservationAvailabilityResponse`. Guardar y validar el número internacional en `/settings/reservations`. Admitir instalaciones anteriores con valor vacío.
- [ ] Obtener el contacto también al acceder por enlace directo o consulta, incluso si se omite la carga inicial de disponibilidad. Construir `https://wa.me/<numero>?text=<mensaje>` con texto codificado y únicamente código de referencia. El cliente decide si envía el mensaje. Si falta el número, ofrecer consulta y copia del código. Mantener aparte la función de compartir.

### Fase 4 · Pase digital y PNG

- [ ] Crear un componente de presentación y un generador local de PNG en `pages/reserve/`. Compartir el modelo de datos y los formatos de fecha, estado, hora y moneda entre pantalla y archivo. Usar el paquete `qrcode` existente y el mismo valor que reconoce Puerta.
- [ ] Diseñar una entrada original de JaranaBar con cabecera oscura, estado visible, código grande, fecha en español, apertura, límite de llegada, titular, personas, zona, mesas, motivo y consumo cuando corresponda. Separar con una línea perforada el bloque blanco del QR. Incluir las reglas esenciales y la política de llegada. Omitir DNI, teléfono y lista de asistentes en el archivo.
- [ ] Usar 760 × 1160 px como base y exportar al doble de resolución. Ajustar altura a textos largos y varias mesas. Reservar margen blanco de cuatro módulos alrededor del QR y evitar recortes, sombras o adornos sobre el código.
- [ ] Generar el archivo al pulsar el botón mediante Canvas y Blob. Nombrarlo `JaranaBar-Pase-<código>.png`. Marcar la descarga iniciada al entregar el archivo al navegador. La página no puede verificar que el usuario lo haya guardado en su dispositivo.
- [ ] Si falla el QR, conservar el código manual y ofrecer reintento. Distinguir claramente solicitudes pendientes, reservas canceladas, inasistencias e ingresos completos. Una imagen antigua siempre se verifica contra el estado actual en Puerta.

### Fase 5 · Puerta y retiro gradual de Cajero

- [ ] En `pages/usuarios/usuarios.{html,ts,css}`, ofrecer «Puerta / Recepción» en creación y edición, con etiqueta legible en la tabla. Reutilizar `ROLE_HOST`. Completar el icono y verificar navegación tras inicio de sesión y PIN en `app.ts`, `app.routes.ts` y `auth.service.ts`.
- [ ] Retirar Cajero de nuevas asignaciones. Para un cajero existente mostrar su rol actual y permitir editar sus datos sin reasignarlo por defecto. En `UsuarioService` impedir altas y cambios nuevos a Cajero, admitiendo la conservación de ese rol en cuentas históricas.
- [ ] Desactivar por defecto el usuario demo de caja en `InitialBarData.java`, `application.properties`, `.env.example` y `docker-compose.yml`. Permitir que las pruebas que dependen del usuario lo activen expresamente.
- [ ] Verificar permisos de Puerta en `DoorControlController`, caja de entradas, turnos y eventos. Puerta ya cuenta con gestión de reservas y funciones de entradas. Validar la restricción a `CAJA-PUERTA`. Probar lectura de QR, código manual, ingreso individual y grupal, e indicar quién ya ingresó sin duplicar registros.
- [ ] Antes de retirar permisos históricos, inventariar usuarios y turnos abiertos y acordar responsables de arqueos, liquidaciones, cobros y comprobantes. Cualquier reasignación masiva queda sujeta a esa decisión.

## 3. Pruebas y criterios de aceptación

| Prueba | Resultado exigido |
|---|---|
| Dos solicitudes HTTP simultáneas con teléfonos distintos, una mesa y zona de confirmación inmediata | Una respuesta 201, otra 409 y una sola reserva confirmada en PostgreSQL. |
| Dos grupos con peticiones de mesas en orden inverso | Sin bloqueo mutuo, asignación parcial ni doble ocupación. Probar también cruce de web con Puerta y aprobación. |
| Hay una alternativa en la misma zona | Dos reservas válidas con mesas distintas. Probar también otra zona, aforo insuficiente y límites a 119, 120 y 121 minutos. |
| Envío inválido, doble clic, pérdida de red y respuesta al vencer | El inválido no ocupa mesa. Un doble clic genera un envío. Una confirmación tardía se muestra y puede recuperarse. |
| Relojes simulados | Verificar 05:00, 00:01, 00:00, cambio de paso, pestaña en segundo plano, recarga y segundo plazo completo. |
| Descarga y recuperación | Abrir el PNG real, leer el QR con un segundo lector y comparar el código con Puerta. Probar nombre largo, varias mesas, error de generación, consulta y WhatsApp configurado o vacío. |
| Permisos | Crear y editar Puerta, entrar a su pantalla, intentar accesos ajenos vía API, conservar un cajero histórico y rechazar una asignación nueva. |
| Diseño | Revisar las tres anchuras en ambos temas. Sin desplazamiento horizontal, botones tapados, texto cortado ni QR deformado. Revisar también errores, expiración y estados pendientes. |

### Ejecución prevista

1. Usar PostgreSQL 16 de pruebas, con la configuración de `jaranabar_test`. En `ReservationsAndDoorIntegrationTest` sincronizar dos peticiones independientes con datos previamente confirmados y verificar el estado final desde otra transacción. Repetir la carrera varias veces.
2. Desde `backend/`, ejecutar `.\mvnw.cmd "-Dtest=ReservationsAndDoorIntegrationTest" test` y luego `.\mvnw.cmd test`. Incluir pruebas de roles, configuración, datos iniciales y regresión de caja.
3. Desde `frontend/`, ampliar `reserve.spec.ts`, `door.spec.ts`, `navegacion.spec.ts` y cubrir personal y configuración. Ejecutar `npm test -- --watch=false` y `npm run build`.
4. En navegador, recorrer `/reservar`, `/usuarios/personal`, `/puerta` y `/settings/reservations` con datos de prueba. Comparar capturas iniciales y finales, probar el archivo fuera de la página y corregir defectos antes de cerrar.
5. Informar resultados, archivos modificados, ejemplos visuales con datos ficticios y cualquier prueba pendiente. Antes del despliegue, validar la actualización sobre una base existente y la vuelta a la versión anterior conservando reservas, usuarios e historial.

## 4. Estado de la revisión inicial

Se inspeccionaron el formulario de escritorio en Chrome y el código de reservas, descarga, administración de personal, Puerta y concurrencia. La vista de prueba del pase agotó el tiempo de conexión. La revisión visual del pase, Puerta y móvil, las pruebas automatizadas y la validación de concurrencia corresponden a la ejecución del plan.
