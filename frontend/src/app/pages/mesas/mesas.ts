import { EditableNumber } from '../../directives/editable-number';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { CommonModule, NgClass } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { PanelLateral } from '../../components/panel-lateral/panel-lateral';
import { WaiterShiftBanner } from '../../components/waiter-shift-banner/waiter-shift-banner';
import { QrOrdersPanel } from '../../components/qr-orders-panel/qr-orders-panel';
import { catchError, forkJoin, of } from 'rxjs';
import { extraerErrorApi } from '../../models/api-error';
import { DetallePedido } from '../../models/detalle-pedido.model';
import { QrOrderSummary, TableSession } from '../../models/kiosk.model';
import { Mesa, MesaDTO } from '../../models/mesa.model';
import { Pedido } from '../../models/pedido.model';
import { AuthService } from '../../services/auth.service';
import { BusinessProfileService } from '../../services/business-profile.service';
import { MesaService } from '../../services/mesa.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PedidoService } from '../../services/pedido.service';
import { QrOperationsService } from '../../services/qr-operations.service';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { VentaService } from '../../services/venta.service';

const INTERVALO_VIVO_MS = 8000;

@Component({
  selector: 'app-mesas',
  imports: [EditableNumber, CommonModule, FormsModule, NgClass, PanelLateral, QrOrdersPanel, WaiterShiftBanner],
  templateUrl: './mesas.html',
  styleUrl: './mesas.css',
})
export class Mesas implements OnInit, OnDestroy {
  protected auth = inject(AuthService);
  protected businessProfile = inject(BusinessProfileService);
  private mesaService = inject(MesaService);
  private pedidoService = inject(PedidoService);
  private qrOps = inject(QrOperationsService);
  private reservationDoorService = inject(ReservationDoorService);
  private ventaService = inject(VentaService);
  private notif = inject(NotificacionService);
  private router = inject(Router);

  // Mesas, comandas activas, sesiones y órdenes QR pendientes (se cargan juntas en cada sincronización)
  mesas = signal<Mesa[]>([]);
  pedidosActivos = signal<Pedido[]>([]);
  sesionesActivas = signal<TableSession[]>([]);
  ordenesQrPendientes = signal<QrOrderSummary[]>([]);
  qrModalMesa = signal<Mesa | null>(null);
  qrDataUrl = signal<string | null>(null);
  qrUrlTexto = computed(() => {
    const m = this.qrModalMesa();
    if (!m?.qrToken) return '';
    return `${window.location.origin}/m/${m.qrToken}`;
  });
  cargando = signal<boolean>(false);
  filtro = signal<string>('TODAS');
  private sincronizando = false;
  private intervaloVivo: ReturnType<typeof setInterval> | null = null;

  // Estado del modal de nueva/editar mesa (solo Admin)
  modalCrear = signal<boolean>(false);
  editandoMesaId = signal<number | null>(null);
  nuevoNumero = signal<string>('');
  nuevaCapacidad = signal<number>(4);
  nuevaCapacidadMaxima = signal<number>(6);
  nuevaZona = signal<string>('Salón Principal');
  zonasConfiguradas = signal<string[]>([]);
  nuevoReservable = signal<boolean>(true);
  guardando = signal<boolean>(false);

  // Modal para trasladar o fusionar la cuenta de una mesa con otra, y confirmación de eliminación
  moverMesa = signal<{ mesa: Mesa; tipo: 'TRASLADAR' | 'FUSIONAR' } | null>(null);
  mesaAEliminar = signal<Mesa | null>(null);
  destinoId = signal<number | null>(null);

  // Panel de detalle vivo: al depender del id y de los signals cargados, se refresca solo con el polling
  mesaDetalleId = signal<number | null>(null);
  mesaDetalle = computed(() => this.mesas().find((m) => m.id === this.mesaDetalleId()) ?? null);
  pedidoDetalle = computed(() => {
    const id = this.mesaDetalleId();
    return id ? this.pedidosPorMesa().get(id) ?? null : null;
  });
  sesionDetalle = computed(() => {
    const id = this.mesaDetalleId();
    return id ? this.sesionesActivas().find((s) => s.tableId === id) ?? null : null;
  });
  ordenesQrDetalle = computed(() => {
    const id = this.mesaDetalleId();
    return id ? this.ordenesQrPendientes().filter((q) => q.tableId === id) : [];
  });
  totalQrDetalle = computed(() =>
    this.ordenesQrDetalle().reduce((acc, q) => acc + (Number(q.totalAmount) || 0), 0)
  );
  // Título y estado del panel lateral de detalle
  tituloDetalle = computed(() => {
    const m = this.mesaDetalle();
    return m ? `${this.obtenerIconoZona(m)} ${m.numeroMesa}` : '';
  });
  subtituloDetalle = computed(() => {
    const m = this.mesaDetalle();
    if (!m) return null;
    const estado = m.estado === 'PIDIENDO_CUENTA' ? '🔔 Pidiendo cuenta' : m.estado === 'LIBRE' ? '● Libre' : '🔒 Ocupada';
    const p = this.pedidoDetalle();
    return p ? `${estado} · 👥 ${p.numeroComensales} · Comanda #${p.id}` : estado;
  });
  listosDetalle = computed(() => (this.pedidoDetalle()?.detalles ?? []).filter((d) => d.estadoPreparacion === 'LISTO'));

  // Ítems o comandas con una petición en curso (evita dobles toques)
  procesando = signal<Set<string>>(new Set());

  // Comanda activa de cada mesa indexada por id de mesa
  pedidosPorMesa = computed(() => {
    const mapa = new Map<number, Pedido>();
    for (const p of this.pedidosActivos()) {
      if (p.mesa?.id != null) mapa.set(p.mesa.id, p);
    }
    return mapa;
  });

  // Mesas candidatas como destino según el tipo de operación
  destinosDisponibles = computed(() => {
    const m = this.moverMesa();
    if (!m) return [];
    return this.mesas().filter((x) => {
      if (x.id === m.mesa.id) return false;
      return m.tipo === 'TRASLADAR' ? x.estado === 'LIBRE' : x.estado !== 'LIBRE';
    });
  });

  puedeCobrar = computed(() => this.auth.esAdmin() || this.auth.esCajero() ||
    (this.auth.esMesero() && !!this.businessProfile.profile().waiterPersonalShiftEnabled
      && this.pedidoDetalle()?.usuario?.username === this.auth.sesion()?.username));
  // El backend solo permite despachar/atender QR a Mesero y Admin (el cajero vería 403 en claim)
  puedeEntregar = computed(() => this.auth.esAdmin() || this.auth.esMesero());

  puedeConfirmarCobroQr(order: QrOrderSummary): boolean {
    if (this.auth.esAdmin()) return true;
    if (!this.auth.esMesero() || !this.businessProfile.profile().waiterPersonalShiftEnabled) return false;
    if (!order.assignedWaiterUsername) return true;
    return order.assignedWaiterUsername === this.auth.sesion()?.username;
  }

  bloqueadoPorOtroMozo(order: QrOrderSummary): boolean {
    return this.auth.esMesero()
      && !!order.assignedWaiterUsername
      && order.assignedWaiterUsername !== this.auth.sesion()?.username;
  }

  // Cómputos reactivos de estado del salón
  totalMesas = computed(() => this.mesas().length);
  libres = computed(() => this.mesas().filter((m) => m.estado === 'LIBRE').length);
  ocupadas = computed(() => this.mesas().filter((m) => m.estado === 'OCUPADA').length);
  pidiendoCuenta = computed(() => this.mesas().filter((m) => m.estado === 'PIDIENDO_CUENTA').length);
  mesasConListos = computed(() => this.mesas().filter((m) => this.listosDeMesa(m) > 0).length);

  // Mesas filtradas para la cuadrícula
  mesasFiltradas = computed(() => {
    const f = this.filtro();
    if (f === 'TODAS') return this.mesas();
    if (f === 'LISTOS') return this.mesas().filter((m) => this.listosDeMesa(m) > 0);
    return this.mesas().filter((m) => m.estado === f);
  });

  ngOnInit(): void {
    this.businessProfile.ensureLoaded();
    this.cargarMesas();
    if (this.auth.esAdmin()) {
      this.reservationDoorService.listReservationZones()
        .pipe(catchError(() => of([])))
        .subscribe((zones) => this.zonasConfiguradas.set(zones.map((z) => z.name)));
    }
    // Salón en vivo: se sincroniza solo con la pestaña visible y sin superponer peticiones
    this.intervaloVivo = setInterval(() => {
      if (!document.hidden && !this.cargando()) this.cargarMesas(true);
    }, INTERVALO_VIVO_MS);
  }

  ngOnDestroy(): void {
    if (this.intervaloVivo) clearInterval(this.intervaloVivo);
  }

  obtenerIconoZona(mesa: Mesa): string {
    const z = (mesa.zoneName || mesa.numeroMesa).toUpperCase();
    if (z.includes('VIP') || z.includes('BOX')) return '🍸';
    if (z.includes('TERRAZA')) return '⛱️';
    if (z.includes('CATEDRAL')) return '🏛️';
    if (z.includes('BARRA')) return '🍹';
    return '🍽️';
  }

  obtenerZona(mesa: Mesa): string {
    if (mesa.zoneName && mesa.zoneName.trim()) return mesa.zoneName;
    const n = mesa.numeroMesa.toUpperCase();
    if (n.includes('VIP')) return 'VIP Lounge';
    if (n.includes('BARRA')) return 'Barra';
    if (n.includes('TERRAZA')) return 'Terraza';
    return 'Salón Principal';
  }

  etiquetaReservaGrupo(mesa: Mesa): string | null {
    const ses = this.sesionDe(mesa);
    if (!ses?.reservationId) return null;
    const hermanas = this.sesionesActivas()
      .filter((s) => s.reservationId === ses.reservationId && s.tableId !== mesa.id)
      .map((s) => s.tableNumber);
    const code = ses.reservationCode ? ` ${ses.reservationCode}` : '';
    return hermanas.length > 0
      ? `🎟️ Reserva${code} · Unida con ${hermanas.join(', ')}`
      : `🎟️ Reserva${code}`;
  }

  // --- Datos de la comanda de cada mesa ---

  pedidoDe(m: Mesa): Pedido | null {
    return this.pedidosPorMesa().get(m.id) ?? null;
  }

  sesionDe(m: Mesa): TableSession | null {
    return this.sesionesActivas().find((s) => s.tableId === m.id) ?? null;
  }

  ordenesQrDeMesa(m: Mesa): QrOrderSummary[] {
    return this.ordenesQrPendientes().filter((q) => q.tableId === m.id);
  }

  totalQrDeMesa(m: Mesa): number {
    return this.ordenesQrDeMesa(m).reduce((acc, q) => acc + (Number(q.totalAmount) || 0), 0);
  }

  etiquetaEstadoQr(status: string): string {
    switch (status) {
      case 'PENDING_DIGITAL_VERIFY': return 'Verificar voucher';
      case 'PENDING_WAITER_CASH': return 'Cobrar en mesa';
      case 'COLLECTED_BY_WAITER': return 'Por liquidar en caja';
      case 'VERIFIED_AND_SETTLED': return 'Liquidado';
      case 'REJECTED': return 'Rechazado';
      default: return status;
    }
  }

  // Unidades listas para recoger (suma de cantidades de los ítems LISTO)
  listosDeMesa(m: Mesa): number {
    return (this.pedidoDe(m)?.detalles ?? [])
      .filter((d) => d.estadoPreparacion === 'LISTO')
      .reduce((acc, d) => acc + d.cantidad, 0);
  }

  // Texto del aviso: "en barra" si todo lo listo es de barra; si hay cocina, "para recoger"
  textoListos(m: Mesa): string {
    const n = this.listosDeMesa(m);
    const listos = (this.pedidoDe(m)?.detalles ?? []).filter((d) => d.estadoPreparacion === 'LISTO');
    const soloBarra = listos.every((d) => d.estacion !== 'COCINA');
    const plural = n === 1 ? 'listo' : 'listos';
    return soloBarra ? `🍸 ${n} ${plural} en barra` : `🍽️ ${n} ${plural} para recoger`;
  }

  itemsDeMesa(m: Mesa): number {
    return (this.pedidoDe(m)?.detalles ?? []).reduce((acc, d) => acc + d.cantidad, 0);
  }

  etiquetaEstado(estado: string): string {
    switch (estado) {
      case 'PENDIENTE': return 'Pendiente';
      case 'EN_PREPARACION': return 'En preparación';
      case 'LISTO': return 'Listo';
      case 'ENTREGADO': return 'Entregado';
      default: return estado;
    }
  }

  // --- Sincronización ---

  // Carga mesas + comandas activas en paralelo. silencioso: sin spinner (polling)
  cargarMesas(silencioso: boolean = false): void {
    if (this.sincronizando) return;
    this.sincronizando = true;
    if (!silencioso) this.cargando.set(true);
    let parcialFallida = false;
    forkJoin({
      mesas: this.mesaService.listarTodas(),
      pedidos: this.pedidoService.listarActivosEnMesas().pipe(catchError(() => { parcialFallida = true; return of([] as Pedido[]); })),
      sesiones: this.qrOps.listActiveSessions().pipe(catchError(() => { parcialFallida = true; return of([] as TableSession[]); })),
      ordenesQr: this.qrOps.listPendingOrders().pipe(catchError(() => { parcialFallida = true; return of([] as QrOrderSummary[]); })),
    }).subscribe({
      next: ({ mesas, pedidos, sesiones, ordenesQr }) => {
        this.mesas.set(mesas);
        this.pedidosActivos.set(pedidos);
        this.sesionesActivas.set(sesiones);
        this.ordenesQrPendientes.set(ordenesQr);
        this.sincronizando = false;
        this.cargando.set(false);
        if (parcialFallida && !silencioso) {
          this.notif.mostrar('No se pudo cargar toda la información del salón.', 'aviso');
        }
      },
      error: () => {
        this.sincronizando = false;
        this.cargando.set(false);
        if (!silencioso) this.notif.mostrar('Error al sincronizar las mesas del salón.');
      },
    });
  }

  // --- Acciones ---

  // Abrir mesa sin pedido (se sientan antes de ordenar)
  abrirMesa(mesa: Mesa): void {
    this.mesaService.abrirMesa(mesa.id).subscribe({
      next: (actualizada) => {
        this.actualizarMesaEnLista(actualizada);
        this.notif.mostrar(`${mesa.numeroMesa} abierta sin pedido.`);
      },
      error: (e) => this.mostrarError(e, 'No se pudo abrir la mesa.'),
    });
  }

  // Pre-cuenta vía POST /ventas/mesa/{id}/pre-cuenta: valida que haya consumos antes de pasar a PIDIENDO_CUENTA
  solicitarCuenta(mesa: Mesa): void {
    const clave = 'precuenta-' + mesa.id;
    if (this.estaProcesando(clave)) return;
    this.marcar(clave, true);
    this.ventaService.obtenerPreCuentaPorMesa(mesa.id).subscribe({
      next: (pedido) => {
        this.marcar(clave, false);
        this.notif.mostrar(`🧾 Pre-cuenta de ${mesa.numeroMesa}: S/ ${pedido.totalAcumulado.toFixed(2)}.`);
        this.cargarMesas(true);
      },
      error: (e) => {
        this.marcar(clave, false);
        this.mostrarError(e, 'No se pudo solicitar la cuenta (¿la mesa tiene consumos?).');
      },
    });
  }

  // Liberar mesa (solo si no tiene comanda activa; el backend también lo valida)
  liberarMesa(mesa: Mesa): void {
    this.mesaService.liberarMesa(mesa.id).subscribe({
      next: (actualizada) => {
        this.actualizarMesaEnLista(actualizada);
        this.notif.mostrar(`${mesa.numeroMesa} liberada.`);
      },
      error: (e) => this.mostrarError(e, 'No se pudo liberar la mesa.'),
    });
  }

  // Despachar un ítem LISTO
  entregarItem(d: DetallePedido): void {
    const clave = 'item-' + d.id;
    if (this.estaProcesando(clave)) return;
    this.marcar(clave, true);
    this.pedidoService.marcarEntregado(d.id).subscribe({
      next: () => {
        this.marcar(clave, false);
        this.notif.mostrar(`✓ ${d.producto.nombre} entregado.`);
        this.cargarMesas(true);
      },
      error: (e) => {
        this.marcar(clave, false);
        this.mostrarError(e, 'No se pudo registrar la entrega.');
        this.cargarMesas(true);
      },
    });
  }

  // Entregar en bloque todo lo LISTO de la comanda
  entregarTodos(pedido: Pedido): void {
    const clave = 'pedido-' + pedido.id;
    if (this.estaProcesando(clave)) return;
    this.marcar(clave, true);
    this.pedidoService.entregarTodosListos(pedido.id).subscribe({
      next: () => {
        this.marcar(clave, false);
        this.notif.mostrar('✓ Ítems listos entregados en la mesa.');
        this.cargarMesas(true);
      },
      error: (e) => {
        this.marcar(clave, false);
        this.mostrarError(e, 'No se pudieron entregar los ítems.');
        this.cargarMesas(true);
      },
    });
  }

  // Tomar pedido / agregar ronda (la mesa se abre sola al enviar la primera comanda)
  irAComanda(mesa: Mesa): void {
    this.router.navigate(['/caja/pedidos'], { queryParams: { mesaId: mesa.id } });
  }

  // Redirigir a caja para cobrar
  irACaja(mesa: Mesa): void {
    this.router.navigate(['/caja'], { queryParams: { mesaId: mesa.id } });
  }

  // Reclamar sesión QR desde el panel de detalle de la mesa
  atenderSesionQr(session: TableSession): void {
    const clave = 'qr-claim-' + session.id;
    if (this.estaProcesando(clave)) return;
    this.marcar(clave, true);
    this.qrOps.claimSession(session.id).subscribe({
      next: (res) => {
        this.marcar(clave, false);
        this.notif.mostrar(`✓ Ahora atiendes ${res.tableNumber}.`);
        this.cargarMesas(true);
      },
      error: (e) => {
        this.marcar(clave, false);
        this.mostrarError(e, 'No se pudo asignar la mesa.');
        this.cargarMesas(true);
      },
    });
  }

  // Confirmar cobro en mesa de una orden QR en efectivo/mixto directamente desde el panel lateral
  confirmarCobroQr(order: QrOrderSummary): void {
    const clave = 'qr-collect-' + order.qrPaymentId;
    if (this.estaProcesando(clave)) return;
    this.marcar(clave, true);
    this.qrOps.collectCash(order.qrPaymentId).subscribe({
      next: () => {
        this.marcar(clave, false);
        this.notif.mostrar(`✓ Cobro confirmado en ${order.tableNumber} · Orden #${order.orderId} enviada al KDS.`);
        this.cargarMesas(true);
      },
      error: (e) => {
        this.marcar(clave, false);
        this.mostrarError(e, 'No se pudo confirmar el cobro en mesa.');
        this.cargarMesas(true);
      },
    });
  }

  // Panel de detalle vivo
  abrirDetalle(mesa: Mesa): void {
    this.mesaDetalleId.set(mesa.id);
  }

  cerrarDetalle(): void {
    this.mesaDetalleId.set(null);
  }

  // Abrir modal de creación
  abrirModalCrear(): void {
    this.editandoMesaId.set(null);
    this.nuevoNumero.set(`Mesa ${this.mesas().length + 1}`);
    this.nuevaCapacidad.set(4);
    this.nuevaCapacidadMaxima.set(6);
    this.nuevaZona.set('Salón Principal');
    this.nuevoReservable.set(true);
    this.modalCrear.set(true);
  }

  abrirModalEditar(mesa: Mesa): void {
    this.editandoMesaId.set(mesa.id);
    this.nuevoNumero.set(mesa.numeroMesa);
    this.nuevaCapacidad.set(mesa.capacidad);
    this.nuevaCapacidadMaxima.set(mesa.capacidadMaxima ?? mesa.capacidad);
    this.nuevaZona.set(mesa.zoneName ?? 'Salón Principal');
    this.nuevoReservable.set(mesa.reservable ?? true);
    this.modalCrear.set(true);
  }

  // Guardar nueva o editada mesa (solo Admin)
  guardarNuevaMesa(): void {
    if (!this.nuevoNumero().trim()) return;
    const cap = Number(this.nuevaCapacidad());
    const capMax = Number(this.nuevaCapacidadMaxima()) || cap;
    if (!Number.isInteger(cap) || cap < 1) {
      this.notif.mostrar('La capacidad debe ser un número entero mayor o igual a 1.');
      return;
    }
    if (capMax < cap) {
      this.notif.mostrar('El aforo máximo en grupo no puede ser menor a la capacidad sentados.');
      return;
    }
    this.guardando.set(true);
    const dto: MesaDTO = {
      numeroMesa: this.nuevoNumero().trim(),
      capacidad: cap,
      capacidadMaxima: capMax,
      zoneName: this.nuevaZona().trim() || null,
      reservable: this.nuevoReservable(),
    };
    const editId = this.editandoMesaId();
    const request$ = editId != null ? this.mesaService.actualizar(editId, dto) : this.mesaService.crear(dto);
    request$.subscribe({
      next: (guardada) => {
        if (editId != null) {
          this.actualizarMesaEnLista(guardada);
          this.notif.mostrar(`Mesa ${guardada.numeroMesa} actualizada.`);
        } else {
          this.mesas.update((list) => [...list, guardada]);
          this.notif.mostrar(`Mesa ${guardada.numeroMesa} creada en el plano.`);
        }
        this.modalCrear.set(false);
        this.editandoMesaId.set(null);
        this.guardando.set(false);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, editId != null ? 'Error al actualizar la mesa.' : 'Error al crear la mesa.');
      },
    });
  }

  // Eliminar mesa (solo Admin y si está libre; el backend rechaza mesas con historial)
  eliminarMesa(mesa: Mesa): void {
    this.mesaAEliminar.set(mesa);
  }

  confirmarEliminarMesa(): void {
    const mesa = this.mesaAEliminar();
    if (!mesa || this.guardando()) return;
    this.guardando.set(true);
    this.mesaService.eliminar(mesa.id).subscribe({
      next: () => {
        this.guardando.set(false);
        this.mesaAEliminar.set(null);
        this.mesas.update((list) => list.filter((m) => m.id !== mesa.id));
        this.notif.mostrar(`Mesa ${mesa.numeroMesa} eliminada.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mesaAEliminar.set(null);
        this.mostrarError(e, 'No se puede eliminar la mesa.');
      },
    });
  }

  abrirModalMover(mesa: Mesa, tipo: 'TRASLADAR' | 'FUSIONAR'): void {
    this.cerrarDetalle();
    this.destinoId.set(null);
    this.moverMesa.set({ mesa, tipo });
  }

  confirmarMover(): void {
    const m = this.moverMesa();
    const destino = this.destinoId();
    if (!m || !destino || this.guardando()) return;

    this.guardando.set(true);
    const peticion =
      m.tipo === 'TRASLADAR'
        ? this.mesaService.trasladarMesa(m.mesa.id, destino)
        : this.mesaService.fusionarMesas(m.mesa.id, destino);

    peticion.subscribe({
      next: () => {
        this.guardando.set(false);
        this.moverMesa.set(null);
        this.cargarMesas();
        this.notif.mostrar(
          m.tipo === 'TRASLADAR'
            ? `Cuenta de ${m.mesa.numeroMesa} trasladada con éxito.`
            : `Cuenta de ${m.mesa.numeroMesa} fusionada con éxito.`
        );
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'No se pudo completar la operación.');
      },
    });
  }

  estaProcesando(clave: string): boolean {
    return this.procesando().has(clave);
  }

  private marcar(clave: string, activo: boolean): void {
    this.procesando.update((set) => {
      const copia = new Set(set);
      if (activo) copia.add(clave);
      else copia.delete(clave);
      return copia;
    });
  }

  private mostrarError(e: any, fallback: string): void {
    const msg = extraerErrorApi(e, fallback);
    if (msg) this.notif.mostrar(msg);
  }

  private actualizarMesaEnLista(actualizada: Mesa): void {
    this.mesas.update((list) => list.map((m) => (m.id === actualizada.id ? actualizada : m)));
  }

  async abrirModalQr(mesa: Mesa): Promise<void> {
    this.qrModalMesa.set(mesa);
    this.qrDataUrl.set(null);
    if (!mesa.qrToken) return;
    const url = `${window.location.origin}/m/${mesa.qrToken}`;
    try {
      const QRCode = (await import('qrcode')).default;
      const dataUrl = await QRCode.toDataURL(url, { width: 280, margin: 2 });
      this.qrDataUrl.set(dataUrl);
    } catch {
      this.notif.mostrar('No se pudo generar la imagen QR.');
    }
  }

  toggleQrMesa(mesa: Mesa): void {
    const next = !(mesa.qrEnabled ?? true);
    this.mesaService.toggleQr(mesa.id, next).subscribe({
      next: (actualizada) => {
        this.actualizarMesaEnLista(actualizada);
        this.qrModalMesa.set(actualizada);
        this.notif.mostrar(next ? `QR activado en ${mesa.numeroMesa}` : `QR pausado en ${mesa.numeroMesa}`);
      },
      error: (e) => this.mostrarError(e, 'No se pudo actualizar el estado del QR.'),
    });
  }

  regenerarQrMesa(mesa: Mesa): void {
    this.mesaService.regenerateQr(mesa.id).subscribe({
      next: (actualizada) => {
        this.actualizarMesaEnLista(actualizada);
        void this.abrirModalQr(actualizada);
        this.notif.mostrar(`Nuevo QR generado para ${mesa.numeroMesa}`);
      },
      error: (e) => this.mostrarError(e, 'No se pudo regenerar el QR.'),
    });
  }

  async copiarLinkQr(): Promise<void> {
    const url = this.qrUrlTexto();
    if (!url) return;
    try {
      await navigator.clipboard.writeText(url);
      this.notif.mostrar('Enlace de kiosco copiado al portapapeles.');
    } catch {
      this.notif.mostrar('No se pudo copiar el enlace del kiosco.', 'error');
    }
  }

  imprimirQr(): void {
    window.print();
  }
}
