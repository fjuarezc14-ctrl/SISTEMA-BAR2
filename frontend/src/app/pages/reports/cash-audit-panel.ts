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
    <section aria-labelledby="cash-audit-title">
      <h3 id="cash-audit-title">Bitácora de caja</h3>
      <div class="filters">
        <label>Evento
          <select #eventType [disabled]="loading()" (change)="load(0, eventType.value, register.value)">
            <option value="">Todos</option>
            @for (event of events; track event[0]) {
              <option [value]="event[0]">{{ event[1] }}</option>
            }
          </select>
        </label>
        <label>Caja
          <select #register [disabled]="loading()" (change)="load(0, eventType.value, register.value)">
            <option value="">Todas</option>
            @for (entry of registers(); track entry.id) {
              <option [value]="entry.id">{{ entry.code }}</option>
            }
          </select>
        </label>
        <button type="button" class="btn-secundario" [disabled]="loading()"
            (click)="load(page(), eventType.value, register.value)">Actualizar</button>
      </div>
      @if (loading()) {
        <p role="status">Consultando la bitácora.</p>
      } @else if (error(); as message) {
        <p role="alert">{{ message }}</p>
      } @else if (result(); as data) {
        @if (data.items.length) {
          <div class="tabla-scroll" tabindex="0" role="region" aria-label="Eventos de caja">
            <table>
              <thead><tr><th>Fecha</th><th>Evento</th><th>Usuario</th><th>Usuario afectado</th><th>Caja</th>
                <th>Turno caja</th><th>Turno mozo</th><th>Monto</th><th>Detalle</th></tr></thead>
              <tbody>
                @for (item of data.items; track item.id) {
                  <tr>
                    <td>{{ item.createdAt | date:'dd/MM/yyyy HH:mm' }}</td>
                    <td>{{ labels[item.eventType] }}</td>
                    <td>#{{ item.actorId }}</td><td>{{ item.targetUserId ?? '—' }}</td>
                    <td>{{ registerCode(item.cashRegisterId) }}</td>
                    <td>{{ item.shiftId ?? '—' }}</td><td>{{ item.waiterShiftId ?? '—' }}</td>
                    <td>{{ item.amount == null ? '—' : (item.amount | currency:'PEN':'S/ ') }}</td>
                    <td>{{ item.detail ?? '—' }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <p>No hay eventos con estos filtros.</p>
        }
        <div class="filters">
          <button type="button" class="btn-secundario" [disabled]="page() === 0"
              (click)="load(page() - 1, eventType.value, register.value)">Anterior</button>
          <span>Página {{ page() + 1 }}</span>
          <button type="button" class="btn-secundario" [disabled]="!data.hasNext"
              (click)="load(page() + 1, eventType.value, register.value)">Siguiente</button>
        </div>
      }
    </section>
  `,
  styles: `
    :host { display: block; margin-block: 1rem; }
    .filters { display: flex; flex-wrap: wrap; align-items: center; gap: .75rem; margin-block: .75rem; }
    table { width: 100%; border-collapse: collapse; }
    th, td { text-align: start; padding: .5rem; }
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
