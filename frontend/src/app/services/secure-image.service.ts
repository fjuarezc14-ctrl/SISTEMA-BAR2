import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';
import { environment } from '../../environments/environment';

/**
 * Descarga imágenes protegidas por JWT (QR en administración, capturas de pago) como blob.
 * Un <img src> no envía el header Authorization, por eso se pide con HttpClient (pasa por authInterceptor)
 * y se muestra con una Object URL. Quien la usa debe liberarla con revoke() al dejar de mostrarla.
 */
@Injectable({ providedIn: 'root' })
export class SecureImageService {
  private http = inject(HttpClient);

  // apiPath: ruta que devuelve el backend, ej. "/api/v1/payment-method-settings/YAPE/qr-image?v=123"
  loadObjectUrl(apiPath: string): Observable<string> {
    return this.http.get(this.toApiUrl(apiPath), { responseType: 'blob' }).pipe(map((blob) => URL.createObjectURL(blob)));
  }

  revoke(objectUrl: string | null | undefined): void {
    if (objectUrl) URL.revokeObjectURL(objectUrl);
  }

  // Las rutas del backend empiezan con /api; environment.apiUrl ya incluye el prefijo /api (o la URL completa en desarrollo)
  toApiUrl(apiPath: string): string {
    if (!apiPath.startsWith('/api/')) {
      throw new Error('Ruta de imagen no permitida');
    }
    return environment.apiUrl + apiPath.substring('/api'.length);
  }
}
