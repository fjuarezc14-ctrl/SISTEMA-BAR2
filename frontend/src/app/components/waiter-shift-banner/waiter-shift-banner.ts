import { Component, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { WaiterShiftService } from '../../services/waiter-shift.service';

@Component({
  selector: 'app-waiter-shift-banner',
  imports: [RouterLink],
  template: `
    @if (hasOpenShift() === false) {
      <p class="notice">Abre tu turno para cobrar efectivo de órdenes QR.
        <a routerLink="/caja/mi-turno">Ir a mi turno</a>
      </p>
    } @else {
      <p><a routerLink="/caja/mi-turno">Mi turno de mozo</a></p>
    }
  `,
  styles: `
    .notice {
      padding: .75rem;
      border-radius: var(--radio-lg);
      border: 1px solid var(--color-borde-suave);
      background: var(--color-aviso-suave);
    }
  `,
})
export class WaiterShiftBanner implements OnInit {
  private readonly service = inject(WaiterShiftService);
  readonly hasOpenShift = signal<boolean | null>(null);

  ngOnInit(): void {
    this.service.current().subscribe({
      next: view => this.hasOpenShift.set(view.shift?.status === 'OPEN'),
      error: () => this.hasOpenShift.set(null),
    });
  }
}
