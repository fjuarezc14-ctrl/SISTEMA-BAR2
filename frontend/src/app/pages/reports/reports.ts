import { CashAuditPanel } from './cash-audit-panel';
import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { Subscription, finalize } from 'rxjs';
import { extraerErrorApi } from '../../models/api-error';
import { CashRegisterStatus } from '../../models/cash-register.model';
import { ReportCell, ReportData, ReportFilter, ReportFormat, ReportKind } from '../../models/report.model';
import { BusinessProfileService } from '../../services/business-profile.service';
import { CashRegisterService } from '../../services/cash-register.service';
import { NotificacionService } from '../../services/notificacion.service';
import { ReportService } from '../../services/report.service';

type Preset = 'today' | 'last-night' | 'last-week' | 'month' | 'custom';
type ReportTab = ReportKind | 'cash-audit';

@Component({
  selector: 'app-reports',
  imports: [DatePipe, FormsModule, CashAuditPanel],
  templateUrl: './reports.html',
  styleUrl: './reports.css',
})
export class Reports implements OnInit {
  private readonly api = inject(ReportService);
  private readonly registersApi = inject(CashRegisterService);
  private readonly businessProfile = inject(BusinessProfileService);
  private readonly notifications = inject(NotificacionService);
  private readonly destroyRef = inject(DestroyRef);
  private request?: Subscription;
  private appliedFilter?: ReportFilter;

  readonly tabs = computed<ReadonlyArray<{ id: ReportTab; label: string }>>(() => {
    const showWaiterCash = !!this.businessProfile.profile().waiterPersonalShiftEnabled;
    return [
      { id: 'cash', label: 'Multicaja' },
      ...(showWaiterCash ? [{ id: 'waiter-cash' as const, label: 'Efectivo por mozo' }] : []),
      { id: 'sales', label: 'Ventas y carta' },
      { id: 'staff', label: 'Personal' },
      { id: 'admissions', label: 'Reservas y aforo' },
      { id: 'inventory', label: 'Inventario' },
      { id: 'cash-audit', label: 'Bitácora de caja' },
    ];
  });

  readonly presets: ReadonlyArray<{ id: Preset; label: string }> = [
    { id: 'today', label: 'Hoy' },
    { id: 'last-night', label: 'Turno anoche' },
    { id: 'last-week', label: 'Últimos 7 días' },
    { id: 'month', label: 'Este mes' },
    { id: 'custom', label: 'Rango personalizado' },
  ];

  readonly type = signal<ReportTab>('cash');
  readonly preset = signal<Preset>('today');
  readonly from = signal('');
  readonly to = signal('');
  readonly registerId = signal<number | null>(null);
  readonly registers = signal<CashRegisterStatus[]>([]);
  readonly report = signal<ReportData | null>(null);
  readonly error = signal<string | null>(null);
  readonly loading = signal(false);
  readonly exporting = signal<'xlsx' | 'pdf' | null>(null);

  private readonly numberFormatters = {
    NUMBER: new Intl.NumberFormat('es-PE', { maximumFractionDigits: 0 }),
    DECIMAL: new Intl.NumberFormat('es-PE', { maximumFractionDigits: 2 }),
    MONEY: new Intl.NumberFormat('es-PE', { style: 'currency', currency: 'PEN' }),
    PERCENT: new Intl.NumberFormat('es-PE', { style: 'percent', maximumFractionDigits: 2 }),
  };

  ngOnInit(): void {
    this.businessProfile.ensureLoaded();
    this.registersApi.list(true).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (registers) => this.registers.set(registers),
      error: (error) => this.showError(error, 'No se pudieron cargar las cajas'),
    });
    this.applyPreset('today');
  }

  selectTab(tab: ReportTab): void {
    if (this.type() === tab) return;
    this.type.set(tab);
    if (tab !== 'cash-audit') {
      this.load();
    }
  }

  onRegisterChange(registerId: number | null): void {
    this.registerId.set(registerId);
    if (this.type() !== 'cash-audit' && this.preset() !== 'custom') {
      this.load();
    }
  }

  applyPreset(preset: Preset): void {
    this.preset.set(preset);
    if (preset === 'custom') return;
    const today = this.todayInLima();
    let from = `${today}T00:00`;
    let to = `${this.addDays(today, 1)}T00:00`;
    if (preset === 'last-week') from = `${this.addDays(today, -6)}T00:00`;
    if (preset === 'month') from = `${today.slice(0, 7)}-01T00:00`;
    if (preset === 'last-night') {
      from = `${this.addDays(today, -1)}T18:00`;
      to = `${today}T06:00`;
    }
    this.from.set(from);
    this.to.set(to);
    this.load();
  }

  load(): void {
    const active = this.type();
    if (active === 'cash-audit') return;
    this.request?.unsubscribe();
    this.appliedFilter = undefined;
    this.report.set(null);
    this.error.set(null);
    const filter = { from: this.from(), to: this.to(), cashRegisterId: this.registerId() };
    if (!filter.from || !filter.to || filter.from >= filter.to) {
      this.error.set('Selecciona un rango de fechas válido.');
      return;
    }
    this.loading.set(true);
    this.request = this.api.load(active, filter).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => this.loading.set(false)),
    ).subscribe({
      next: (result) => {
        this.appliedFilter = filter;
        this.report.set(result);
      },
      error: (error) => this.error.set(extraerErrorApi(error, 'No se pudo cargar el reporte.') ?? 'No se pudo cargar el reporte.'),
    });
  }

  download(format: 'xlsx' | 'pdf'): void {
    const filter = this.appliedFilter;
    const type = this.type();
    if (!filter || this.exporting() || type === 'cash-audit') return;
    this.exporting.set(format);
    this.api.download(type, format, filter).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => this.exporting.set(null)),
    ).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = `TAITA DISCO-${type}-${filter.from.slice(0, 10)}.${format}`;
        link.click();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
      },
      error: (error) => this.showError(error, 'No se pudo descargar el reporte'),
    });
  }

  format(value: ReportCell, format: ReportFormat): string {
    if (value == null) return '—';
    if (typeof value !== 'number' || format === 'TEXT') return String(value);
    return this.numberFormatters[format].format(format === 'PERCENT' ? value / 100 : value);
  }

  isNegative(value: ReportCell): boolean {
    return typeof value === 'number' && value < 0;
  }

  barPercent(section: ReportData['sections'][number], rowIndex: number, colIndex: number): number | null {
    if (section.rows.length < 2) return null;
    const firstMoneyCol = section.columns.findIndex((c) => c.format === 'MONEY');
    if (firstMoneyCol !== colIndex) return null;
    const current = section.rows[rowIndex]?.[colIndex];
    if (typeof current !== 'number' || current <= 0) return null;
    let max = 0;
    for (const row of section.rows) {
      const val = row[colIndex];
      if (typeof val === 'number' && val > max) max = val;
    }
    if (max <= 0) return null;
    return Math.max(4, Math.min(100, Math.round((current / max) * 100)));
  }

  private todayInLima(): string {
    const parts = new Intl.DateTimeFormat('en-CA', {
      timeZone: 'America/Lima', year: 'numeric', month: '2-digit', day: '2-digit',
    }).formatToParts();
    const value = (type: Intl.DateTimeFormatPartTypes) => parts.find((part) => part.type === type)?.value;
    return `${value('year')}-${value('month')}-${value('day')}`;
  }

  private addDays(date: string, days: number): string {
    const value = new Date(`${date}T00:00:00Z`);
    value.setUTCDate(value.getUTCDate() + days);
    return value.toISOString().slice(0, 10);
  }

  private showError(error: unknown, fallback: string): void {
    this.notifications.mostrar(extraerErrorApi(error, fallback) ?? fallback, 'error');
  }
}
