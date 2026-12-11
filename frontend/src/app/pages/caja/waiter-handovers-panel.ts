import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, inject, input, OnInit, output, signal } from '@angular/core';
import { finalize } from 'rxjs';
import { extraerErrorApi } from '../../models/api-error';
import { NotificacionService } from '../../services/notificacion.service';
import { PendingWaiterHandover, WaiterShiftService } from '../../services/waiter-shift.service';

@Component({
  selector: 'app-waiter-handovers-panel',
  imports: [CurrencyPipe, DatePipe],
  template: `
    <section aria-labelledby="waiter-handovers-title">
      <h3 id="waiter-handovers-title">Rendiciones pendientes</h3>
      <button type="button" class="btn-secundario" [disabled]="busy()" (click)="load()">Actualizar</button>
      @if (!canReceive()) {
        <p>Abre tu turno de caja para recibir efectivo.</p>
      }

      @if (loading()) {
        <p role="status">Consultando rendiciones.</p>
      } @else if (error(); as message) {
        <p role="alert">{{ message }}</p>
      } @else {
        @for (handover of pending(); track handover.id) {
          <article>
            <h4>{{ handover.waiterName }} · Turno #{{ handover.id }}</h4>
            <p>{{ handover.closedAt | date:'short' }}</p>
            <p>Efectivo contado {{ handover.countedCash | currency:'PEN':'S/ ' }}</p>
            <p>Diferencia {{ handover.difference | currency:'PEN':'S/ ' }}</p>
            @if (selected() === handover.id) {
              <label>
                Nota (opcional)
                <input #note maxlength="200" [disabled]="busy()" />
              </label>
              <p>Confirma que recibiste el efectivo contado para liquidar todas las órdenes del turno.</p>
              <button type="button" class="btn btn-exito" [disabled]="busy() || !canReceive()"
                  (click)="receive(handover, note.value)">Confirmar recepción</button>
              <button type="button" class="btn-secundario" [disabled]="busy()" (click)="selected.set(null)">
                Cancelar
              </button>
            } @else {
              <button type="button" class="btn" [disabled]="busy() || !canReceive()"
                  (click)="selected.set(handover.id)">Recibir efectivo</button>
            }
          </article>
        } @empty {
          <p>No hay rendiciones pendientes.</p>
        }
      }
    </section>
  `,
  styles: `
    :host { display: block; margin-block: 1rem; }
    section { display: grid; gap: .75rem; justify-items: start; }
    article { width: 100%; border-block-start: 1px solid currentColor; padding-block: .75rem; }
    article button + button { margin-inline-start: 0; }
    article { display: flex; flex-wrap: wrap; gap: .5rem; align-items: center; }
  `,
})
export class WaiterHandoversPanel implements OnInit {
  private readonly shifts = inject(WaiterShiftService);
  private readonly notifications = inject(NotificacionService);
  readonly canReceive = input.required<boolean>();
  readonly received = output<void>();
  readonly pending = signal<PendingWaiterHandover[]>([]);
  readonly selected = signal<number | null>(null);
  readonly loading = signal(false);
  readonly saving = signal(false);
  readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  busy(): boolean {
    return this.saving() || this.loading();
  }

  load(): void {
    if (this.busy()) return;
    this.loading.set(true);
    this.error.set(null);
    this.shifts.pendingHandovers().pipe(finalize(() => this.loading.set(false))).subscribe({
      next: pending => this.pending.set(pending),
      error: err => this.error.set(extraerErrorApi(err, 'No se pudieron consultar las rendiciones.')
        ?? 'No se pudieron consultar las rendiciones.'),
    });
  }

  receive(handover: PendingWaiterHandover, note: string): void {
    if (!this.canReceive() || this.busy()) return;
    this.saving.set(true);
    this.shifts.receive(handover.id, note.trim()).pipe(finalize(() => this.saving.set(false))).subscribe({
      next: () => {
        this.pending.update(orders => orders.filter(order => order.id !== handover.id));
        this.selected.set(null);
        this.received.emit();
        this.notifications.mostrar('Rendición recibida.', 'exito');
      },
      error: err => {
        const message = extraerErrorApi(err, 'No se pudo recibir la rendición.');
        if (message) this.notifications.mostrar(message, 'error');
      },
    });
  }
}
