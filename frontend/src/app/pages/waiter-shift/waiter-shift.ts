import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CashDenominationCounter, countCash } from '../../components/cash-denomination-counter/cash-denomination-counter';
import { extraerErrorApi } from '../../models/api-error';
import { NotificacionService } from '../../services/notificacion.service';
import { WaiterShiftService, WaiterShiftView } from '../../services/waiter-shift.service';

@Component({
  selector: 'app-waiter-shift',
  imports: [CurrencyPipe, DatePipe, RouterLink, CashDenominationCounter],
  templateUrl: './waiter-shift.html',
  styles: `
    :host { display: block; max-width: 48rem; margin-inline: auto; }
    section {
      border: 1px solid var(--color-borde-suave);
      background: var(--bg-superficie);
      border-radius: var(--radio-lg);
      padding: var(--card-padding);
      margin-block: 1rem;
    }
    .actions { display: flex; gap: .5rem; flex-wrap: wrap; margin-block-start: 1rem; }
    @media (max-width: 319.98px) {
      .actions > button { flex: 1 1 100%; }
      ul { padding-inline-start: 1rem; }
    }
  `,
})
export class WaiterShiftPage implements OnInit {
  private readonly service = inject(WaiterShiftService);
  private readonly notifications = inject(NotificacionService);
  readonly view = signal<WaiterShiftView | null>(null);
  readonly loading = signal(false);
  readonly saving = signal(false);
  readonly counting = signal(false);
  readonly denominations = signal<Record<string, number>>({});
  readonly counted = computed(() => countCash(this.denominations()));

  ngOnInit(): void {
    this.refresh();
  }

  refresh(): void {
    if (this.loading() || this.saving()) return;
    this.loading.set(true);
    this.service.current().subscribe({
      next: view => {
        this.view.set(view);
        this.loading.set(false);
      },
      error: error => {
        this.loading.set(false);
        this.showError(error, 'No se pudo consultar el turno.');
      },
    });
  }

  open(): void {
    if (this.saving() || this.loading() || this.view()?.shift?.status === 'OPEN') return;
    this.saving.set(true);
    this.service.open().subscribe({
      next: shift => {
        this.view.set({ shift, orders: [] });
        this.saving.set(false);
        this.notifications.mostrar('Turno abierto.', 'exito');
      },
      error: error => {
        this.saving.set(false);
        this.showError(error, 'No se pudo abrir el turno.');
        if (error?.status === 409) this.refresh();
      },
    });
  }

  startCount(): void {
    this.denominations.set({});
    this.counting.set(true);
  }

  close(): void {
    const shift = this.view()?.shift;
    if (!shift || this.saving() || this.loading() || shift.status !== 'OPEN' || !this.counting()) return;
    if (this.counted() > 99999999.99) {
      this.notifications.mostrar('El conteo supera el máximo permitido.', 'error');
      return;
    }
    this.saving.set(true);
    this.service.close(shift.id, this.counted(), this.denominations()).subscribe({
      next: closed => {
        this.view.update(view => ({ shift: closed, orders: view?.orders ?? [] }));
        this.saving.set(false);
        this.counting.set(false);
        this.notifications.mostrar('Arqueo registrado. Entrega el efectivo contado en caja.', 'exito');
        this.refresh();
      },
      error: error => {
        this.saving.set(false);
        this.showError(error, 'No se pudo rendir el turno.');
      },
    });
  }

  private showError(error: unknown, fallback: string): void {
    const message = extraerErrorApi(error, fallback);
    if (message) this.notifications.mostrar(message, 'error');
  }
}
