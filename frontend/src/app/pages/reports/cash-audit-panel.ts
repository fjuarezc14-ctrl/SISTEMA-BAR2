import { CurrencyPipe, DatePipe } from '@angular/common';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Component, DestroyRef, inject, input, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { environment } from '../../../environments/environment';
import { extraerErrorApi } from '../../models/api-error';
import { CashRegisterStatus } from '../../models/cash-register.model';

const eventLabels = {
  SHIFT_OPENED: 'Apertura de caja',
  OPENING_DIFFERENCE: 'Diferencia de apertura',
  OPENING_OVERRIDE: 'Apertura autorizada',
  WAITER_SHIFT_OPENED: 'Apertura de turno de mozo',
  FLOAT_GIVEN: 'Entrega de sencillo',
  WAITER_SHIFT_CLOSED: 'Arqueo de mozo',
  WAITER_HANDOVER: 'Rendición recibida',
  FORCE_CLOSE: 'Cierre forzado',
};

interface CashAuditPage {
  items: {
    id: number;
    eventType: keyof typeof eventLabels;
    actorId: number;
    targetUserId: number | null;
    cashRegisterId: number | null;
    shiftId: number | null;
    waiterShiftId: number | null;
    amount: number | null;
    detail: string | null;
    createdAt: string;
  }[];
  hasNext: boolean;
}

@Component({
  selector: 'app-cash-audit-panel',
  imports: [CurrencyPipe, DatePipe],
  template: `
    <section class="audit-card" aria-labelledby="cash-audit-title">
      <header class="audit-head">
        <div>
          <h3 id="cash-audit-title">Bitácora de caja</h3>
          <p class="audit-sub">Movimientos de apertura, entregas de sencillo, arqueos y cierres</p>
        </div>
        <button type="button" class="btn-secundario" [disabled]="loading()"
            (click)="load(page(), eventType.value, register.value)">🔄 Actualizar</button>
      </header>

      <div class="audit-filters">
        <label>Evento
          <select #eventType [disabled]="loading()" (change)="load(0, eventType.value, register.value)">
            <option value="">Todos los eventos</option>
            @for (event of events; track event[0]) {
              <option [value]="event[0]">{{ event[1] }}</option>
            }
          </select>
        </label>
        <label>Caja
          <select #register [disabled]="loading()" (change)="load(0, eventType.value, register.value)">
            <option value="">Todas las cajas</option>
            @for (entry of registers(); track entry.id) {
              <option [value]="entry.id">{{ entry.code }}</option>
            }
          </select>
        </label>
      </div>

      @if (loading()) {
        <div class="audit-state" role="status">Consultando la bitácora…</div>
      } @else if (error(); as message) {
        <div class="audit-state audit-error" role="alert">{{ message }}</div>
      } @else if (result(); as data) {
        @if (data.items.length) {
          <div class="tabla-scroll" tabindex="0" role="region" aria-label="Eventos de caja">
            <table class="tabla-ancha">
              <thead>
                <tr>
                  <th>Fecha</th>
                  <th>Evento</th>
                  <th>Actor</th>
                  <th>Afectado</th>
                  <th>Caja</th>
                  <th>Turno caja</th>
                  <th>Turno mozo</th>
                  <th class="numeric">Monto</th>
                  <th>Detalle</th>
                </tr>
              </thead>
              <tbody>
                @for (item of data.items; track item.id) {
                  <tr>
                    <td>{{ item.createdAt | date:'dd/MM/yyyy HH:mm' }}</td>
                    <td><span class="event-pill">{{ labels[item.eventType] }}</span></td>
                    <td>#{{ item.actorId }}</td>
                    <td>{{ item.targetUserId ? '#' + item.targetUserId : '—' }}</td>
                    <td>{{ registerCode(item.cashRegisterId) }}</td>
                    <td>{{ item.shiftId ?? '—' }}</td>
                    <td>{{ item.waiterShiftId ?? '—' }}</td>
                    <td class="numeric">{{ item.amount == null ? '—' : (item.amount | currency:'PEN':'S/ ') }}</td>
                    <td>{{ item.detail ?? '—' }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <div class="audit-state">No hay eventos registrados con estos filtros.</div>
        }
        <div class="audit-pager">
          <button type="button" class="btn-secundario" [disabled]="page() === 0"
              (click)="load(page() - 1, eventType.value, register.value)">← Anterior</button>
          <span>Página {{ page() + 1 }}</span>
          <button type="button" class="btn-secundario" [disabled]="!data.hasNext"
              (click)="load(page() + 1, eventType.value, register.value)">Siguiente →</button>
        </div>
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .audit-card {
      min-width: 0;
      display: grid;
      gap: 1rem;
      padding: var(--card-padding);
      border: 1px solid var(--color-borde-suave);
      border-radius: var(--radio-lg);
      background: var(--bg-superficie);
      box-shadow: var(--sombra-sm);
    }
    .audit-head {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: 0.75rem;
    }
    .audit-head h3 { margin: 0; font-size: 1.05rem; font-weight: 800; }
    .audit-sub { margin: 0.2rem 0 0; font-size: 0.85rem; color: var(--texto-secundario); }
    .audit-filters {
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
    }
    .audit-filters label {
      display: grid;
      flex: 1 1 12rem;
      gap: 0.3rem;
      margin: 0;
      font-size: 0.82rem;
      font-weight: 600;
      color: var(--texto-secundario);
    }
    .audit-filters select { width: 100%; margin: 0; }
    .numeric { text-align: right; font-family: var(--font-mono); font-variant-numeric: tabular-nums; }
    .event-pill {
      display: inline-block;
      padding: 0.18rem 0.55rem;
      border-radius: var(--radio-full);
      background: var(--bg-destacado);
      font-size: 0.78rem;
      font-weight: 600;
      white-space: nowrap;
    }
    .audit-state {
      padding: 1.75rem 1rem;
      text-align: center;
      border-radius: var(--radio-md);
      background: var(--bg-destacado);
      color: var(--texto-secundario);
      font-size: 0.9rem;
    }
    .audit-error {
      background: var(--color-peligro-suave);
      color: var(--color-peligro-texto);
    }
    .audit-pager {
      display: flex;
      justify-content: center;
      align-items: center;
      gap: 0.85rem;
      font-size: 0.86rem;
      font-weight: 600;
      color: var(--texto-secundario);
    }
  `,
})
export class CashAuditPanel implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  readonly registers = input.required<CashRegisterStatus[]>();
  readonly labels = eventLabels;
  readonly events = Object.entries(eventLabels);
  readonly page = signal(0);
  readonly result = signal<CashAuditPage | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.load(0, '', '');
  }

  registerCode(id: number | null): string {
    if (id == null) return '—';
    return this.registers().find(register => register.id === id)?.code ?? `#${id}`;
  }

  load(page: number, eventType: string, registerId: string): void {
    if (this.loading()) return;
    let params = new HttpParams().set('page', page);
    if (eventType) params = params.set('eventType', eventType);
    if (registerId) params = params.set('cashRegisterId', registerId);
    this.page.set(page);
    this.loading.set(true);
    this.error.set(null);
    this.http.get<CashAuditPage>(`${environment.apiUrl}/v1/cash-audit-events`, { params })
      .pipe(takeUntilDestroyed(this.destroyRef), finalize(() => this.loading.set(false)))
      .subscribe({
        next: data => this.result.set(data),
        error: err => this.error.set(extraerErrorApi(err, 'No se pudo consultar la bitácora.')
          ?? 'No se pudo consultar la bitácora.'),
      });
  }
}
