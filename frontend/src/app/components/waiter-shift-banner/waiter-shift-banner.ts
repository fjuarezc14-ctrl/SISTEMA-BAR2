import { Component, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { WaiterShiftService } from '../../services/waiter-shift.service';
import { BusinessProfileService } from '../../services/business-profile.service';

@Component({
  selector: 'app-waiter-shift-banner',
  imports: [RouterLink],
  template: `
    @if (businessProfile.profile().waiterPersonalShiftEnabled) {
    @if (hasOpenShift() === false) {
      <div class="shift-banner shift-banner-aviso" role="status">
        <span>⚠ Abre tu turno personal para cobrar efectivo de órdenes QR.</span>
        <a class="shift-link-btn" routerLink="/caja/mi-turno">Abrir mi turno →</a>
      </div>
    } @else if (hasOpenShift() === true) {
      <div class="shift-banner shift-banner-ok">
        <span class="shift-dot" aria-hidden="true"></span>
        <span>Turno personal activo</span>
        <a class="shift-link-inline" routerLink="/caja/mi-turno">Ver Mi turno →</a>
      </div>
    }
    }
  `,
  styles: `
    .shift-banner {
      display: inline-flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.65rem;
      margin-bottom: 0.9rem;
      padding: 0.45rem 0.85rem;
      border-radius: var(--radio-md, 16px);
      font-size: 0.84rem;
      font-weight: 500;
    }
    .shift-banner-aviso {
      border: 1px solid var(--color-aviso, #d97706);
      background: var(--color-aviso-suave, #fffbeb);
      color: var(--texto-principal, #18181b);
    }
    .shift-banner-ok {
      border: 1px solid var(--color-borde-suave, #efece6);
      background: var(--bg-superficie, #ffffff);
      color: var(--texto-secundario, #57534e);
      box-shadow: var(--sombra-sm);
    }
    .shift-dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: var(--color-exito, #059669);
    }
    .shift-link-btn,
    .shift-link-inline {
      display: inline-flex;
      align-items: center;
      min-height: 44px;
      padding-inline: 0.35rem;
      color: var(--color-primario, #e0482d);
      font-weight: 700;
      text-decoration: none;
    }
    .shift-link-btn:hover,
    .shift-link-inline:hover {
      text-decoration: underline;
    }
  `,
})
export class WaiterShiftBanner implements OnInit {
  private readonly service = inject(WaiterShiftService);
  protected readonly businessProfile = inject(BusinessProfileService);
  readonly hasOpenShift = signal<boolean | null>(null);

  ngOnInit(): void {
    this.businessProfile.ensureLoaded();
    this.service.current().subscribe({
      next: view => this.hasOpenShift.set(view.shift?.status === 'OPEN'),
      error: () => this.hasOpenShift.set(null),
    });
  }
}
