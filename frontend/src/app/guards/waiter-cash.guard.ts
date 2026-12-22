import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { AuthService } from '../services/auth.service';
import { BusinessProfileService } from '../services/business-profile.service';

/**
 * Impide que un mesero acceda a las pantallas de cobro/turno personal (/caja y /caja/mi-turno)
 * cuando la configuración global waiterPersonalShiftEnabled está desactivada.
 * Permite siempre el paso a /caja/pedidos (toma de comandas), cajeros y administradores.
 */
export const waiterCashGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  if (!auth.esMesero()) return true;
  const businessProfile = inject(BusinessProfileService);
  const router = inject(Router);
  if (businessProfile.profile().waiterPersonalShiftEnabled) return true;
  return businessProfile.refresh().pipe(
    map((profile) =>
      profile?.waiterPersonalShiftEnabled ? true : router.createUrlTree(['/servicio'])
    ),
    catchError(() => of(router.createUrlTree(['/servicio'])))
  );
};
