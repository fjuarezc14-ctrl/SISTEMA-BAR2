import { EditableNumber } from '../../directives/editable-number';
import { CurrencyPipe } from '@angular/common';
import { Component, computed, model } from '@angular/core';

const DENOMINATIONS = ['200', '100', '50', '20', '10', '5', '2', '1', '0.50', '0.20', '0.10'];

export function countCash(quantities: Record<string, number>): number {
  return DENOMINATIONS.reduce(
    (cents, denomination) => cents + Math.round(Number(denomination) * 100) * (quantities[denomination] ?? 0),
    0,
  ) / 100;
}

@Component({
  selector: 'app-cash-denomination-counter',
  imports: [CurrencyPipe, EditableNumber],
  template: `
    <fieldset>
      <legend>Conteo por denominación</legend>
      <div class="denominations">
        @for (denomination of denominations; track denomination) {
          <label>
            S/ {{ denomination }}
            <input type="number" appEditableNumber inputmode="numeric" min="0" max="999999999" step="1"
                   [value]="quantities()[denomination] ?? ''"
                   (input)="setQuantity(denomination, $event)" />
          </label>
        }
      </div>
      <output aria-live="polite">
        <span>Total contado</span><strong>{{ total() | currency:'PEN':'S/ ' }}</strong>
      </output>
    </fieldset>
  `,
  styles: `
    .denominations {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(100%, 5rem), 1fr));
      gap: .5rem;
      margin-block: .5rem;
    }
    fieldset {
      min-inline-size: 0;
      margin: 0;
      padding: var(--card-padding);
      border: 1px solid var(--color-borde);
      border-radius: var(--radio-md);
    }
    legend { padding-inline: .35rem; font-weight: 600; }
    label { min-inline-size: 0; margin: 0; }
    input { width: 100%; min-height: 44px; margin: .25rem 0 0; padding-inline: .45rem; text-align: center; }
    output {
      display: flex;
      align-items: baseline;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: .35rem .75rem;
      padding: .65rem;
      background: var(--bg-destacado);
      border-radius: var(--radio-md);
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class CashDenominationCounter {
  readonly denominations = DENOMINATIONS;
  readonly quantities = model<Record<string, number>>({});
  readonly total = computed(() => countCash(this.quantities()));

  setQuantity(denomination: string, event: Event): void {
    const input = event.target as HTMLInputElement;
    const value = input.value === '' ? 0 : input.valueAsNumber;
    if (!Number.isInteger(value) || value < 0 || value > 999999999) {
      input.value = String(this.quantities()[denomination] ?? '');
      return;
    }
    this.quantities.update(quantities => ({ ...quantities, [denomination]: value }));
  }
}
