import { CommonModule } from '@angular/common';
import { Component, computed, inject, input, OnDestroy, OnInit, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { forkJoin } from 'rxjs';
import { extraerErrorApi } from '../../models/api-error';
import { QrOrderSummary, TableSession, WaiterOption } from '../../models/kiosk.model';
import { AuthService } from '../../services/auth.service';
import { BusinessProfileService } from '../../services/business-profile.service';
import { NotificacionService } from '../../services/notificacion.service';
import { QrOperationsService } from '../../services/qr-operations.service';
import { SecureImageService } from '../../services/secure-image.service';

@Component({
  selector: 'app-qr-orders-panel',
  imports: [CommonModule, FormsModule],
  templateUrl: './qr-orders-panel.html',
  styleUrl: './qr-orders-panel.css',
})
export class QrOrdersPanel implements OnInit, OnDestroy {
  mode = input<'WAITER' | 'CASHIER'>('WAITER');
  cashCollectionEnabled = input(true);
  updated = output<void>();

  protected auth = inject(AuthService);
  protected businessProfile = inject(BusinessProfileService);
  private qrOps = inject(QrOperationsService);
  private secureImage = inject(SecureImageService);
  private notif = inject(NotificacionService);
  private router = inject(Router);

  sessions = signal<TableSession[]>([]);
  orders = signal<QrOrderSummary[]>([]);
  busyId = signal<number | null>(null);
  transferSession = signal<TableSession | null>(null);
  transferWaiters = signal<WaiterOption[]>([]);
  targetWaiterId = signal<number | null>(null);
  transferring = signal(false);
  transferableSessions = computed(() => {
    const username = this.auth.sesion()?.username;
    return this.sessions().filter((session) => session.status === 'ACTIVE' && (
      this.auth.esAdmin() || session.assignedWaiterUsername === username
    ));
  });

  // Modal visor de captura de comprobante (descarga con JWT como blob)
  receiptModalUrl = signal<string | null>(null);
  receiptModalTitle = signal<string>('');
  loadingReceipt = signal<boolean>(false);

  // Modal de rechazo con motivo obligatorio
  rejectTarget = signal<QrOrderSummary | null>(null);
  rejectReason = signal<string>('');

  private pollTimer?: ReturnType<typeof setInterval>;

  unclaimedSessions = computed(() => {
    const mesasConOrdenVisible = new Set(this.visibleOrders().map((o) => o.tableId));
    return this.sessions().filter(
      (s) => s.status === 'WAITING_WAITER' && !mesasConOrdenVisible.has(s.tableId)
    );
  });

  // Agrupa sesiones de una misma reserva multi-mesa (ej. Mesa 01 + Mesa 04) en una sola tarjeta
  unclaimedGroups = computed(() => {
    const groups: {
      key: string;
      primaryId: number;
      label: string;
      reservationCode: string | null;
      waitingMinutes: number;
      pendingQrOrdersCount: number;
      sessions: TableSession[];
    }[] = [];
    const byRes = new Map<number, typeof groups[number]>();

    for (const s of this.unclaimedSessions()) {
      if (s.reservationId != null) {
        const existing = byRes.get(s.reservationId);
        if (existing) {
          existing.sessions.push(s);
          existing.label = existing.sessions.map((x) => x.tableNumber).join(' + ');
          existing.waitingMinutes = Math.max(existing.waitingMinutes, s.waitingMinutes);
          existing.pendingQrOrdersCount += s.pendingQrOrdersCount;
          continue;
        }
        const entry = {
          key: `res-${s.reservationId}`,
          primaryId: s.id,
          label: s.tableNumber,
          reservationCode: s.reservationCode ?? null,
          waitingMinutes: s.waitingMinutes,
          pendingQrOrdersCount: s.pendingQrOrdersCount,
          sessions: [s],
        };
        byRes.set(s.reservationId, entry);
        groups.push(entry);
      } else {
        groups.push({
          key: `ses-${s.id}`,
          primaryId: s.id,
          label: s.tableNumber,
          reservationCode: null,
          waitingMinutes: s.waitingMinutes,
          pendingQrOrdersCount: s.pendingQrOrdersCount,
          sessions: [s],
        });
      }
    }
    return groups;
  });

  waitingCashOrders = computed(() =>
    this.orders().filter((o) => o.paymentStatus === 'PENDING_WAITER_CASH')
  );

  canClaimTable = computed(() => this.auth.esMesero() || this.auth.esAdmin());

  canOperateCashOrder(order: QrOrderSummary): boolean {
    if (this.auth.esAdmin() || this.auth.esCajero()) return true;
    if (!this.auth.esMesero() || !this.businessProfile.profile().waiterPersonalShiftEnabled) return false;
    // Híbrido: sin mozo asignado cualquiera cobra en 1 clic; con mozo asignado solo el propietario
    if (!order.assignedWaiterUsername) return true;
    return order.assignedWaiterUsername === this.auth.sesion()?.username;
  }

  canVerifyOrRejectQr(): boolean {
    return this.auth.esAdmin() || this.auth.esCajero()
      || (this.auth.esMesero() && !!this.businessProfile.profile().waiterPersonalShiftEnabled);
  }

  isLockedByOtherWaiter(order: QrOrderSummary): boolean {
    return this.auth.esMesero()
      && !!order.assignedWaiterUsername
      && order.assignedWaiterUsername !== this.auth.sesion()?.username;
  }

  shouldRenderPanel = computed(() =>
    this.visibleOrders().length > 0 ||
    (this.mode() === 'WAITER' && this.canClaimTable() && this.unclaimedSessions().length > 0) ||
    (this.mode() === 'CASHIER' && this.waitingCashOrders().length > 0)
  );

  visibleOrders = computed(() => {
    const list = this.orders();
    if (this.mode() === 'CASHIER') {
      const cashierCanCollectWaiterCash = this.auth.esAdmin() || this.auth.esCajero();
      return list.filter(
        (o) =>
          o.paymentStatus === 'PENDING_DIGITAL_VERIFY' ||
          (cashierCanCollectWaiterCash && o.paymentStatus === 'PENDING_WAITER_CASH') ||
            o.paymentStatus === 'COLLECTED_BY_WAITER'
      );
    }
    return list;
  });

  ngOnInit(): void {
    this.businessProfile.ensureLoaded();
    this.refresh();
    this.pollTimer = setInterval(() => {
      if (document.visibilityState === 'visible') {
        this.refresh();
      }
    }, 6000);
  }

  ngOnDestroy(): void {
    if (this.pollTimer) clearInterval(this.pollTimer);
    this.secureImage.revoke(this.receiptModalUrl());
  }

  refresh(): void {
    forkJoin({
      sessions: this.qrOps.listActiveSessions(),
      orders: this.qrOps.listPendingOrders(),
    }).subscribe({
      next: ({ sessions, orders }) => {
        this.sessions.set(sessions);
        this.orders.set(orders);
      },
    });
  }

  claimTable(session: TableSession): void {
    this.claimGroup({ primaryId: session.id, label: session.tableNumber, sessions: [session] });
  }

  claimGroup(group: { primaryId: number; label: string; sessions: TableSession[] }): void {
    if (this.busyId()) return;
    this.busyId.set(group.primaryId);
    forkJoin(group.sessions.map((s) => this.qrOps.claimSession(s.id))).subscribe({
      next: () => {
        this.busyId.set(null);
        this.notif.mostrar(`Ahora atiendes ${group.label}`, 'exito');
        this.refresh();
        this.updated.emit();
      },
      error: (err) => {
        this.busyId.set(null);
        this.showApiError(err, 'No se pudo reclamar la mesa');
        this.refresh();
      },
    });
  }

  openTransfer(session: TableSession): void {
    this.transferSession.set(session);
    this.transferWaiters.set([]);
    this.targetWaiterId.set(null);
    this.qrOps.listWaiters().subscribe({
      next: (waiters) => {
        if (this.transferSession()?.id === session.id) {
          this.transferWaiters.set(waiters.filter((waiter) => waiter.id !== session.assignedWaiterId));
        }
      },
      error: (error) => this.showApiError(error, 'No se pudo cargar la lista de mozos'),
    });
  }

  confirmTransfer(): void {
    const session = this.transferSession();
    const newWaiterId = this.targetWaiterId();
    if (!session || newWaiterId === null || this.transferring()) return;
    this.transferring.set(true);
    this.qrOps.reassignSession(session.id, newWaiterId).subscribe({
      next: (assigned) => {
        this.transferring.set(false);
        this.transferSession.set(null);
        this.refresh();
        this.updated.emit();
        this.notif.mostrar(`${assigned.tableNumber} transferida a ${assigned.assignedWaiterName}`, 'exito');
      },
      error: (error) => {
        this.transferring.set(false);
        this.showApiError(error, 'No se pudo transferir la mesa');
        this.refresh();
      },
    });
  }

  verifyDigital(order: QrOrderSummary): void {
    if (this.busyId() || (this.auth.esMesero() && !this.cashCollectionEnabled())) return;
    this.busyId.set(order.qrPaymentId);
    this.qrOps.verifyDigital(order.qrPaymentId).subscribe({
      next: () => {
        this.busyId.set(null);
        this.notif.mostrar(`Pago digital confirmado · Orden #${order.orderId} enviada a preparación`, 'exito');
        this.refresh();
        this.updated.emit();
      },
      error: (err) => {
        this.busyId.set(null);
        this.showApiError(err, 'No se pudo confirmar el pago digital');
      },
    });
  }

  abrirEnPos(order: QrOrderSummary): void {
    this.router.navigate(['/caja'], { queryParams: { qrPaymentId: order.qrPaymentId } });
  }

  collectCash(order: QrOrderSummary): void {
    if (this.busyId() || !this.cashCollectionEnabled()) return;
    this.busyId.set(order.qrPaymentId);
    this.qrOps.collectCash(order.qrPaymentId).subscribe({
      next: () => {
        this.busyId.set(null);
        this.notif.mostrar(`Cobro en mesa confirmado · Orden #${order.orderId} enviada a preparación`, 'exito');
        this.refresh();
        this.updated.emit();
      },
      error: (err) => {
        this.busyId.set(null);
        this.showApiError(err, 'No se pudo confirmar el cobro');
      },
    });
  }

  settleCash(order: QrOrderSummary): void {
    if (this.busyId() || !this.cashCollectionEnabled() || order.requiresHandover) return;
    this.busyId.set(order.qrPaymentId);
    this.qrOps.settleCash(order.qrPaymentId).subscribe({
      next: () => {
        this.busyId.set(null);
        this.notif.mostrar(`Orden #${order.orderId} liquidada en tu turno de caja`, 'exito');
        this.refresh();
        this.updated.emit();
      },
      error: (err) => {
        this.busyId.set(null);
        this.showApiError(err, 'No se pudo liquidar en caja');
        if (err?.status === 409) {
          this.refresh();
          this.updated.emit();
        }
      },
    });
  }

  openReceipt(order: QrOrderSummary): void {
    if (!order.receiptUrl) return;
    this.secureImage.revoke(this.receiptModalUrl());
    this.receiptModalUrl.set(null);
    this.receiptModalTitle.set(
      `${order.tableNumber} · Orden #${order.orderId} · Op: ${order.operationCode ?? '—'}`
    );
    this.loadingReceipt.set(true);
    this.secureImage.loadObjectUrl(order.receiptUrl).subscribe({
      next: (objUrl) => {
        this.receiptModalUrl.set(objUrl);
        this.loadingReceipt.set(false);
      },
      error: () => {
        this.loadingReceipt.set(false);
        this.notif.mostrar('No se pudo cargar la captura del comprobante', 'error');
      },
    });
  }

  closeReceipt(): void {
    this.secureImage.revoke(this.receiptModalUrl());
    this.receiptModalUrl.set(null);
    this.loadingReceipt.set(false);
  }

  openReject(order: QrOrderSummary): void {
    this.rejectTarget.set(order);
    this.rejectReason.set('');
  }

  confirmReject(): void {
    const target = this.rejectTarget();
    const reason = this.rejectReason().trim();
    if (!target || !reason) return;
    this.busyId.set(target.qrPaymentId);
    this.qrOps.rejectOrder(target.qrPaymentId, reason).subscribe({
      next: () => {
        this.busyId.set(null);
        this.rejectTarget.set(null);
        this.notif.mostrar(`Orden #${target.orderId} rechazada`, 'exito');
        this.refresh();
        this.updated.emit();
      },
      error: (err) => {
        this.busyId.set(null);
        this.showApiError(err, 'No se pudo rechazar la orden');
      },
    });
  }

  private showApiError(err: any, fallback: string): void {
    const msg = extraerErrorApi(err, fallback);
    if (msg) this.notif.mostrar(msg, 'error');
  }
}
