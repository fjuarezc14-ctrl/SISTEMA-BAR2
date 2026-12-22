import { EditableNumber } from '../../../directives/editable-number';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { extraerErrorApi } from '../../../models/api-error';
import {
  ConsolidatedSummary,
  PAYMENT_METHOD_KEYS,
  PaymentMethodKey,
  RegisterSummary,
  ShiftSummary,
} from '../../../models/cash-register.model';
import { finalize } from 'rxjs';
import { BusinessProfileService } from '../../../services/business-profile.service';
import { CajaService } from '../../../services/caja.service';
import { CashRegisterService } from '../../../services/cash-register.service';
import { NotificacionService } from '../../../services/notificacion.service';
import { ReportService } from '../../../services/report.service';

type RangePreset = 'TODAY' | 'YESTERDAY' | 'LAST_7_DAYS' | 'THIS_MONTH' | 'CUSTOM';

const AUTO_REFRESH_MS = 30000;

// Fecha local en formato ISO yyyy-MM-dd (sin conversión a UTC, que cambiaría el día en Lima por la noche)
function toIsoDate(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function addDays(date: Date, days: number): Date {
  const copy = new Date(date);
  copy.setDate(copy.getDate() + days);
  return copy;
}

/**
 * Caja › Consolidado Multicaja (solo Administrador).
 * Muestra la recaudación de cada caja y sus turnos dentro del rango, con desglose por método de pago
 * y el resultado de los arqueos ciegos. Permite al Administrador cerrar un turno abandonado.
 */
@Component({
  selector: 'app-cash-consolidated',
  imports: [EditableNumber, DatePipe, FormsModule],
  templateUrl: './cash-consolidated.html',
  styleUrl: './cash-consolidated.css',
})
export class CashConsolidated implements OnInit, OnDestroy {
  private cashRegisterService = inject(CashRegisterService);
  private cajaService = inject(CajaService);
  private reportService = inject(ReportService);
  protected businessProfile = inject(BusinessProfileService);
  private notif = inject(NotificacionService);

  protected readonly methods = PAYMENT_METHOD_KEYS;
  protected readonly methodLabels: Record<PaymentMethodKey, string> = {
    EFECTIVO: '💵 Efectivo',
    YAPE: '📱 Yape',
    PLIN: '📲 Plin',
    TARJETA: '💳 Tarjeta',
  };

  preset = signal<RangePreset>('TODAY');
  from = signal<string>(toIsoDate(new Date()));
  to = signal<string>(toIsoDate(new Date()));

  summary = signal<ConsolidatedSummary | null>(null);
  loading = signal<boolean>(false);
  exporting = signal<string | null>(null);
  expandedRegisterId = signal<number | null>(null);

  showWaiterSections = computed(() => {
    const s = this.summary();
    return !!this.businessProfile.profile().waiterPersonalShiftEnabled
      || (s?.waiterCashOnHand?.length ?? 0) > 0
      || (s?.receivedHandovers?.length ?? 0) > 0;
  });

  // Cierre administrativo de un turno (ej. cajero que se fue sin cerrar)
  closingShift = signal<{ register: RegisterSummary; shift: ShiftSummary } | null>(null);
  countedCashInput = signal<number>(0);
  forceClose = signal<boolean>(false);
  saving = signal<boolean>(false);

  registersWithActivity = computed(() => (this.summary()?.registers ?? []).filter((r) => r.status !== 'IDLE'));
  idleRegisters = computed(() => (this.summary()?.registers ?? []).filter((r) => r.status === 'IDLE'));

  private refreshTimer?: ReturnType<typeof setInterval>;

  ngOnInit(): void {
    this.businessProfile.ensureLoaded();
    this.load();
    // Refresco automático solo mientras se mira el día de hoy y la pestaña está visible
    this.refreshTimer = setInterval(() => {
      if (!document.hidden && this.preset() === 'TODAY' && !this.closingShift() && !this.loading()) {
        this.load();
      }
    }, AUTO_REFRESH_MS);
  }

  ngOnDestroy(): void {
    if (this.refreshTimer) clearInterval(this.refreshTimer);
  }

  applyPreset(preset: RangePreset): void {
    const today = new Date();
    this.preset.set(preset);
    switch (preset) {
      case 'TODAY':
        this.setRange(today, today);
        break;
      case 'YESTERDAY':
        this.setRange(addDays(today, -1), addDays(today, -1));
        break;
      case 'LAST_7_DAYS':
        this.setRange(addDays(today, -6), today);
        break;
      case 'THIS_MONTH':
        this.setRange(new Date(today.getFullYear(), today.getMonth(), 1), today);
        break;
      case 'CUSTOM':
        return;
    }
    this.load();
  }

  private setRange(start: Date, end: Date): void {
    this.from.set(toIsoDate(start));
    this.to.set(toIsoDate(end));
  }

  applyCustomRange(): void {
    if (!this.from() || !this.to()) {
      this.notif.mostrar('Selecciona la fecha inicial y final.');
      return;
    }
    if (this.to() < this.from()) {
      this.notif.mostrar('La fecha final no puede ser anterior a la inicial.');
      return;
    }
    this.preset.set('CUSTOM');
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.cashRegisterService.consolidatedSummary(this.from(), this.to()).subscribe({
      next: (s) => {
        this.summary.set(s);
        this.loading.set(false);
      },
      error: (e) => {
        this.loading.set(false);
        const msg = extraerErrorApi(e, 'No se pudo cargar el consolidado.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  exportReport(format: 'xlsx' | 'pdf', registerId: number | null = null, registerCode?: string): void {
    if (!this.from() || !this.to() || this.exporting() !== null) return;
    const key = `${format}-${registerId ?? 'all'}`;
    this.exporting.set(key);
    const toDate = new Date(`${this.to()}T00:00:00`);
    const nextDay = toIsoDate(addDays(toDate, 1));
    this.reportService
      .download('cash', format, {
        from: `${this.from()}T00:00`,
        to: `${nextDay}T00:00`,
        cashRegisterId: registerId,
      })
      .pipe(finalize(() => this.exporting.set(null)))
      .subscribe({
        next: (blob) => {
          const url = URL.createObjectURL(blob);
          const link = document.createElement('a');
          link.href = url;
          const suffix = registerCode ? `-${registerCode.toLowerCase()}` : '-multicaja';
          link.download = `reporte-caja${suffix}-${this.from()}.${format}`;
          link.click();
          setTimeout(() => URL.revokeObjectURL(url), 1000);
        },
        error: (e) => {
          const msg = extraerErrorApi(e, 'No se pudo descargar el reporte.');
          if (msg) this.notif.mostrar(msg, 'error');
        },
      });
  }

  toggleRegister(registerId: number): void {
    this.expandedRegisterId.update((current) => (current === registerId ? null : registerId));
  }

  openShiftOf(register: RegisterSummary): ShiftSummary | undefined {
    return register.shifts.find((s) => s.status === 'OPEN');
  }

  startClosing(register: RegisterSummary): void {
    const shift = this.openShiftOf(register);
    if (!shift) return;
    this.countedCashInput.set(0);
    this.forceClose.set(false);
    this.closingShift.set({ register, shift });
  }

  confirmClosing(): void {
    const target = this.closingShift();
    if (!target || this.saving()) return;
    const counted = Number(this.countedCashInput());
    if (!Number.isFinite(counted) || counted < 0) {
      this.notif.mostrar('Ingresa el efectivo contado (0 o mayor).');
      return;
    }
    this.saving.set(true);
    this.cajaService
      .cerrarTurno({
        conteoEfectivoCiego: Math.round(counted * 100) / 100,
        forzarCierre: this.forceClose(),
        shiftId: target.shift.shiftId,
      })
      .subscribe({
        next: (closed) => {
          this.saving.set(false);
          this.closingShift.set(null);
          const diff = closed.diferencia ?? 0;
          this.notif.mostrar(`Turno #${closed.id} de ${target.register.code} cerrado. ${this.differenceText(diff)}.`);
          this.load();
        },
        error: (e) => {
          this.saving.set(false);
          const msg = extraerErrorApi(e, 'No se pudo cerrar el turno.');
          if (msg) this.notif.mostrar(msg);
        },
      });
  }

  money(value: number | null | undefined): string {
    return 'S/ ' + (value ?? 0).toFixed(2);
  }

  differenceText(diff: number | null | undefined): string {
    if (diff == null) return '—';
    if (diff === 0) return 'Cuadre exacto';
    return (diff > 0 ? 'Sobrante ' : 'Faltante ') + this.money(Math.abs(diff));
  }

  statusLabel(status: RegisterSummary['status']): string {
    return status === 'OPEN' ? 'Abierta' : status === 'CLOSED' ? 'Cerrada' : 'Sin movimiento';
  }

  // Porcentaje de un método sobre el gran total (barra de participación)
  share(method: PaymentMethodKey): number {
    const s = this.summary();
    if (!s || s.grandTotal <= 0) return 0;
    return Math.round((s.totalsByMethod[method] / s.grandTotal) * 100);
  }
}
