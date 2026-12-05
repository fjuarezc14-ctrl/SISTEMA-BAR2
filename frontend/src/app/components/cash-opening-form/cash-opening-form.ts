import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AperturaCajaRequest, OpeningChecklist } from '../../models/turno-caja.model';
import { NotificacionService } from '../../services/notificacion.service';
import { CashDenominationCounter, countCash } from '../cash-denomination-counter/cash-denomination-counter';

@Component({
  selector: 'app-cash-opening-form',
  imports: [CurrencyPipe, DatePipe, FormsModule, CashDenominationCounter],
  templateUrl: './cash-opening-form.html',
})
export class CashOpeningForm {
  private readonly notifications = inject(NotificacionService);
  readonly openingChecklist = input.required<OpeningChecklist>();
  readonly saving = input(false);
  readonly submitted = output<AperturaCajaRequest>();
  readonly cancelled = output<void>();
  readonly openingQuantities = signal<Record<string, number>>({});
  readonly openingTotal = computed(() => countCash(this.openingQuantities()));
  readonly openingNote = signal('');
  readonly openingPin = signal('');
  readonly openingContinuityDifference = computed(() => {
    const previous = this.openingChecklist().previousShift?.countedCash;
    return previous == null ? null : Math.round((this.openingTotal() - previous) * 100) / 100;
  });
  readonly openingRequiresApproval = computed(() => {
    const { suggestedOpeningFloat, openingTolerance } = this.openingChecklist();
    return suggestedOpeningFloat !== null &&
      Math.abs(Math.round(this.openingTotal() * 100) - Math.round(suggestedOpeningFloat * 100)) >
        Math.round(openingTolerance * 100);
  });

  submitOpening(): void {
    if (this.saving()) return;
    const countedCash = this.openingTotal();
    if (countedCash > 99999999.99) {
      this.notifications.mostrar('El fondo contado supera el máximo permitido.', 'error');
      return;
    }
    const note = this.openingNote().trim();
    const pin = this.openingPin().trim();
    if (this.openingRequiresApproval() && (!note || !pin)) {
      this.notifications.mostrar('Ingresa el motivo y el PIN de un administrador.', 'error');
      return;
    }
    this.submitted.emit({
      fondoInicial: countedCash,
      denominations: this.openingQuantities(),
      openingNote: note || undefined,
      adminPin: this.openingRequiresApproval() ? pin : undefined,
    });
    this.openingPin.set('');
  }
}
