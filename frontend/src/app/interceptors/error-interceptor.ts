import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthService } from '../services/auth.service';
import { NotificacionService } from '../services/notificacion.service';

// Centraliza 401 (cierra sesión y va a login), 403, 5xx y status 0 (red/CORS); 400/404/409 los resuelve cada pantalla
export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const notif = inject(NotificacionService);

  return next(req).pipe(
    catchError((err: HttpErrorResponse) => {
      // No tratar como sesión vencida: login/PIN ni validación de PIN de supervisor (/anular, /cancelar, /caja/abrir)
      const esAuth = req.url.includes('/auth/')
        || req.url.includes('/anular')
        || req.url.includes('/cancelar')
        || req.url.includes('/caja/abrir')
        || req.url.includes('/waiter-handovers');
      if (err.status === 401 && !esAuth) {
        auth.logout();
        notif.mostrar('Tu sesión venció o no es válida. Ingresa de nuevo.');
        // returnUrl: tras el login vuelve a la pantalla donde estaba
        router.navigate(['/login'], { queryParams: { returnUrl: router.url } });
      } else if (err.status === 403) {
        notif.mostrar('Acceso denegado: no tienes permiso para esta acción.');
      } else if (err.status >= 500) {
        notif.mostrar('Error interno del servidor. Intenta de nuevo más tarde.');
      } else if (err.status === 0) {
        notif.mostrar('No se pudo contactar con la API (¿backend apagado o CORS?).');
      }
      return throwError(() => err);
    }),
  );
};