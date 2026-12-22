import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { catchError, forkJoin, of } from 'rxjs';
import { WaiterShiftBanner } from '../../components/waiter-shift-banner/waiter-shift-banner';
import { extraerErrorApi } from '../../models/api-error';
import { DetallePedido } from '../../models/detalle-pedido.model';
import { QrOrderSummary, TableSession } from '../../models/kiosk.model';
import { Mesa } from '../../models/mesa.model';
import { AuthService } from '../../services/auth.service';
import { BusinessProfileService } from '../../services/business-profile.service';
import { MesaService } from '../../services/mesa.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PedidoService } from '../../services/pedido.service';
import { QrOperationsService } from '../../services/qr-operations.service';

interface GrupoMesaItems {
  mesaId: number;
  mesaNumero: string;
  waiterId: number | null;
  waiterName: string | null;
  waiterUsername?: string | null;
  items: DetallePedido[];
  maxMinutos: number;
}

@Component({
  selector: 'app-servicio',
  imports: [CommonModule, RouterLink, WaiterShiftBanner],
  templateUrl: './servicio.html',
  styleUrl: './servicio.css',
})
export class Servicio implements OnInit, OnDestroy {
  protected auth = inject(AuthService);
  protected businessProfile = inject(BusinessProfileService);
  private mesaService = inject(MesaService);
  private pedidoService = inject(PedidoService);
  private qrOps = inject(QrOperationsService);
  private notif = inject(NotificacionService);
  private router = inject(Router);

  mesas = signal<Mesa[]>([]);
  sesiones = signal<TableSession[]>([]);
  ordenesQr = signal<QrOrderSummary[]>([]);
  colaServicio = signal<DetallePedido[]>([]);
  cargando = signal<boolean>(false);
  procesando = signal<Set<string>>(new Set());
  soloMisMesas = signal<boolean>(true);
  horaActual = signal<number>(Date.now());
  etapaMovil = signal<'cobrar' | 'barra' | 'listos' | 'entregar'>('cobrar');
  sonidoActivo = signal<boolean>(false);

  private intervaloVivo: ReturnType<typeof setInterval> | null = null;
  private intervaloHora: ReturnType<typeof setInterval> | null = null;
  private sincronizando = false;
  private cargaInicialLista = false;
  private readonly onVisibilityChange = () => {
    if (!document.hidden) this.cargarTablero(true);
  };

  puedeCobrarEnServicio = computed(
    () => !this.auth.esMesero() || !!this.businessProfile.profile().waiterPersonalShiftEnabled
  );

  ngOnInit(): void {
    this.businessProfile.ensureLoaded();
    this.soloMisMesas.set(this.auth.esMesero());
    this.cargarTablero();
    document.addEventListener('visibilitychange', this.onVisibilityChange);
    this.intervaloVivo = setInterval(() => {
      if (!document.hidden) this.cargarTablero(true);
    }, 7000);
    this.intervaloHora = setInterval(() => {
      if (!document.hidden) this.horaActual.set(Date.now());
    }, 30000);
  }

  ngOnDestroy(): void {
    document.removeEventListener('visibilitychange', this.onVisibilityChange);
    if (this.intervaloVivo) clearInterval(this.intervaloVivo);
    if (this.intervaloHora) clearInterval(this.intervaloHora);
  }

  cargarTablero(silencioso = false): void {
    if (this.sincronizando) return;
    this.sincronizando = true;
    if (!silencioso) this.cargando.set(true);

    const prevEspera = this.sesionesSinMesero().length;
    const prevListos = this.totalListos();

    forkJoin({
      mesas: this.mesaService.listarTodas().pipe(catchError(() => of([] as Mesa[]))),
      sesiones: this.qrOps.listSessions().pipe(catchError(() => of([] as TableSession[]))),
      ordenesQr: this.qrOps.listPendingOrders().pipe(catchError(() => of([] as QrOrderSummary[]))),
      cola: this.pedidoService.obtenerColaServicioMesas().pipe(catchError(() => of([] as DetallePedido[]))),
    }).subscribe({
      next: ({ mesas, sesiones, ordenesQr, cola }) => {
        this.mesas.set(mesas);
        this.sesiones.set(sesiones);
        this.ordenesQr.set(ordenesQr);
        this.colaServicio.set(cola);
        this.cargando.set(false);
        this.sincronizando = false;

        if (silencioso && this.cargaInicialLista) {
          const nuevosListos = this.totalListos() > prevListos;
          const nuevasMesas = this.sesionesSinMesero().length > prevEspera;
          if (nuevosListos || nuevasMesas) {
            const msg = nuevosListos
              ? 'Hay nuevos pedidos listos en barra'
              : 'Nueva mesa esperando atención';
            this.notif.mostrar(msg);
            if (this.sonidoActivo()) this.emitirAviso();
          }
        }
        this.cargaInicialLista = true;
      },
      error: () => {
        this.cargando.set(false);
        this.sincronizando = false;
      },
    });
  }

  private miNombre = computed(() => this.auth.sesion()?.username ?? null);

  puedeOperar(waiter: string | null | undefined): boolean {
    if (this.auth.esAdmin()) return true;
    const myName = this.miNombre();
    return myName != null && waiter === myName;
  }

  private perteneceAMi(waiterName: string | null | undefined): boolean {
    if (!this.soloMisMesas()) return true;
    const myName = this.miNombre();
    return myName != null && waiterName === myName;
  }

  // Columna 1A: Sesiones esperando mesero (agrupadas por reserva si son multi-mesa)
  sesionesSinMesero = computed(() =>
    this.sesiones().filter((s) => s.status === 'WAITING_WAITER' && s.assignedWaiterId == null)
  );

  gruposSinMesero = computed(() => {
    const grupos: {
      key: string;
      primary: TableSession;
      label: string;
      reservationCode: string | null;
      waitingMinutes: number;
      sessions: TableSession[];
    }[] = [];
    const byRes = new Map<number, typeof grupos[number]>();
    for (const s of this.sesionesSinMesero()) {
      if (s.reservationId != null) {
        const existing = byRes.get(s.reservationId);
        if (existing) {
          existing.sessions.push(s);
          existing.label = existing.sessions.map((x) => x.tableNumber).join(' + ');
          existing.waitingMinutes = Math.max(existing.waitingMinutes, s.waitingMinutes);
          continue;
        }
        const entry = {
          key: `res-${s.reservationId}`,
          primary: s,
          label: s.tableNumber,
          reservationCode: s.reservationCode ?? null,
          waitingMinutes: s.waitingMinutes,
          sessions: [s],
        };
        byRes.set(s.reservationId, entry);
        grupos.push(entry);
      } else {
        grupos.push({
          key: `ses-${s.id}`,
          primary: s,
          label: s.tableNumber,
          reservationCode: null,
          waitingMinutes: s.waitingMinutes,
          sessions: [s],
        });
      }
    }
    return grupos;
  });

  // Columna 1B: Órdenes QR pendientes de cobro en POS
  ordenesPorCobrar = computed(() =>
    this.ordenesQr().filter(
      (q) =>
        q.paymentStatus === 'PENDING_WAITER_CASH' &&
        (q.assignedWaiterId == null || this.perteneceAMi((q as any).assignedWaiterUsername ?? q.assignedWaiterName))
    )
  );

  // Agrupador por mesa para columnas 2, 3 y 4
  private agruparPorEstado(estado: string | string[]): GrupoMesaItems[] {
    const estados = Array.isArray(estado) ? estado : [estado];
    const map = new Map<number, GrupoMesaItems>();
    for (const item of this.colaServicio()) {
      if (!estados.includes(item.estadoPreparacion)) continue;
      if (!this.perteneceAMi((item as any).waiterUsername ?? item.waiterName)) continue;
      const mesaId = item.mesaId;
      if (mesaId == null) continue;
      let grupo = map.get(mesaId);
      if (!grupo) {
        grupo = {
          mesaId,
          mesaNumero: item.mesaNumero ?? `Mesa #${mesaId}`,
          waiterId: item.waiterId ?? null,
          waiterName: item.waiterName ?? null,
          waiterUsername: (item as any).waiterUsername ?? null,
          items: [],
          maxMinutos: 0,
        };
        map.set(mesaId, grupo);
      }
      grupo.items.push(item);
      const mins = this.calcularMinutos(item.fechaHoraEnvio);
      if (mins > grupo.maxMinutos) grupo.maxMinutos = mins;
    }
    return Array.from(map.values()).sort((a, b) => b.maxMinutos - a.maxMinutos);
  }

  gruposEnBarra = computed(() => this.agruparPorEstado(['PENDIENTE', 'EN_PREPARACION']));
  gruposListos = computed(() => this.agruparPorEstado('LISTO'));
  gruposRecogidos = computed(() => this.agruparPorEstado('RECOGIDO'));

  // Mesas activas asignadas al mesero que ya no tienen ítems pendientes ni pagos pendientes (listas para liberar)
  sesionesParaLiberar = computed(() => {
    const mesasConCola = new Set(this.colaServicio().map((d) => d.mesaId).filter((id): id is number => id != null));
    const mesasConQrPendiente = new Set(this.ordenesQr().map((q) => q.tableId));
    return this.sesiones().filter(
      (s) =>
        s.status === 'ACTIVE' &&
        this.perteneceAMi((s as any).assignedWaiterUsername ?? s.assignedWaiterName) &&
        !mesasConCola.has(s.tableId) &&
        !mesasConQrPendiente.has(s.tableId)
    );
  });

  totalPorTomarCobrar = computed(() => this.gruposSinMesero().length + this.ordenesPorCobrar().length);
  totalEnBarra = computed(() => this.gruposEnBarra().reduce((acc, g) => acc + g.items.length, 0));
  totalListos = computed(() => this.gruposListos().reduce((acc, g) => acc + g.items.length, 0));
  totalPorEntregar = computed(() => this.gruposRecogidos().reduce((acc, g) => acc + g.items.length, 0));
  totalColumnaEntrega = computed(() => this.totalPorEntregar() + this.sesionesParaLiberar().length);

  nivelUrgencia(minutos: number): 'normal' | 'alerta' | 'critico' {
    if (minutos >= 10) return 'critico';
    if (minutos >= 5) return 'alerta';
    return 'normal';
  }

  alternarSonido(): void {
    this.sonidoActivo.update((v) => !v);
  }

  private emitirAviso(): void {
    try {
      const AudioCtx = (globalThis as unknown as { AudioContext?: typeof AudioContext }).AudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.value = 880;
      gain.gain.value = 0.06;
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start();
      osc.stop(ctx.currentTime + 0.12);
    } catch {
      // Ignorar en entornos sin soporte de audio
    }
  }

  estaProcesando(key: string): boolean {
    return this.procesando().has(key);
  }

  private setProcesando(key: string, activo: boolean): void {
    const next = new Set(this.procesando());
    if (activo) next.add(key);
    else next.delete(key);
    this.procesando.set(next);
  }

  tomarGrupoMesa(grupo: { primary: TableSession; label: string; sessions: TableSession[] }): void {
    const key = `claim-${grupo.primary.id}`;
    if (this.estaProcesando(key)) return;
    this.setProcesando(key, true);
    forkJoin(grupo.sessions.map((s) => this.qrOps.claimSession(s.id))).subscribe({
      next: () => {
        this.setProcesando(key, false);
        this.notif.mostrar(`${grupo.label} asignada a tu turno`);
        this.cargarTablero(true);
      },
      error: (err) => {
        this.setProcesando(key, false);
        this.notif.mostrar((extraerErrorApi(err, 'No se pudo tomar la mesa') ?? 'No se pudo tomar la mesa'));
        this.cargarTablero(true);
      },
    });
  }

  tomarMesa(session: TableSession): void {
    this.tomarGrupoMesa({ primary: session, label: session.tableNumber, sessions: [session] });
  }

  cobrarEnPos(orden: QrOrderSummary): void {
    this.router.navigate(['/caja'], { queryParams: { qrPaymentId: orden.qrPaymentId } });
  }

  recogerTodoMesa(grupo: GrupoMesaItems): void {
    const key = `pick-mesa-${grupo.mesaId}`;
    if (this.estaProcesando(key)) return;
    this.setProcesando(key, true);
    this.pedidoService.recogerListosDeMesa(grupo.mesaId).subscribe({
      next: () => {
        this.setProcesando(key, false);
        this.notif.mostrar(`Pedido de ${grupo.mesaNumero} recogido de barra`);
        this.cargarTablero(true);
      },
      error: (err) => {
        this.setProcesando(key, false);
        this.notif.mostrar((extraerErrorApi(err, 'No se pudo recoger el pedido') ?? 'No se pudo recoger el pedido'));
      },
    });
  }

  recogerItem(item: DetallePedido): void {
    const key = `pick-item-${item.id}`;
    if (this.estaProcesando(key)) return;
    this.setProcesando(key, true);
    this.pedidoService.marcarRecogido(item.id).subscribe({
      next: () => {
        this.setProcesando(key, false);
        this.cargarTablero(true);
      },
      error: (err) => {
        this.setProcesando(key, false);
        this.notif.mostrar((extraerErrorApi(err, 'No se pudo recoger el ítem') ?? 'No se pudo recoger el ítem'));
      },
    });
  }

  entregarTodoMesa(grupo: GrupoMesaItems): void {
    const key = `deliver-mesa-${grupo.mesaId}`;
    if (this.estaProcesando(key)) return;
    this.setProcesando(key, true);
    this.pedidoService.entregarRecogidosDeMesa(grupo.mesaId).subscribe({
      next: () => {
        this.setProcesando(key, false);
        this.notif.mostrar(`Pedido entregado en ${grupo.mesaNumero}`);
        this.cargarTablero(true);
      },
      error: (err) => {
        this.setProcesando(key, false);
        this.notif.mostrar((extraerErrorApi(err, 'No se pudo marcar como entregado') ?? 'No se pudo marcar como entregado'));
      },
    });
  }

  liberarMesa(mesaId: number, mesaNumero: string): void {
    const key = `free-${mesaId}`;
    if (this.estaProcesando(key)) return;
    this.setProcesando(key, true);
    this.mesaService.liberarMesa(mesaId).subscribe({
      next: () => {
        this.setProcesando(key, false);
        this.notif.mostrar(`${mesaNumero} liberada`);
        this.cargarTablero(true);
      },
      error: (err) => {
        this.setProcesando(key, false);
        this.notif.mostrar((extraerErrorApi(err, 'No se pudo liberar la mesa') ?? 'No se pudo liberar la mesa'));
      },
    });
  }

  calcularMinutos(fechaIso: string): number {
    const t = new Date(fechaIso).getTime();
    if (Number.isNaN(t)) return 0;
    return Math.max(0, Math.floor((this.horaActual() - t) / 60000));
  }
}
