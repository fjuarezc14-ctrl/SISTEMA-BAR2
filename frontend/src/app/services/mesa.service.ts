import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { Mesa, MesaDTO } from '../models/mesa.model';

@Injectable({
  providedIn: 'root'
})
export class MesaService {
  private http = inject(HttpClient);
  private api = `${environment.apiUrl}/v1/mesas`;

  // 1. Listar todas las mesas ordenadas (para la cuadrícula del salón)
  listarTodas(): Observable<Mesa[]> {
    return this.http.get<Mesa[]>(this.api);
  }

  // 2. Filtrar mesas por estado (LIBRE, OCUPADA, PIDIENDO_CUENTA)
  listarPorEstado(estado: string): Observable<Mesa[]> {
    return this.http.get<Mesa[]>(`${this.api}/estado/${estado}`);
  }

  // 3. Obtener mesa puntual por ID
  obtenerPorId(id: number): Observable<Mesa> {
    return this.http.get<Mesa>(`${this.api}/${id}`);
  }

  // 4. Crear nueva mesa en el plano del bar (solo Administrador)
  crear(dto: MesaDTO): Observable<Mesa> {
    return this.http.post<Mesa>(this.api, dto);
  }

  // 5. Actualizar capacidad o identificador de mesa (solo Administrador)
  actualizar(id: number, dto: MesaDTO): Observable<Mesa> {
    return this.http.put<Mesa>(`${this.api}/${id}`, dto);
  }

  // 6. Eliminar mesa física si está libre (solo Administrador)
  eliminar(id: number): Observable<void> {
    return this.http.delete<void>(`${this.api}/${id}`);
  }

  // 7. Apertura de mesa (pasa de LIBRE a OCUPADA)
  abrirMesa(id: number): Observable<Mesa> {
    return this.http.post<Mesa>(`${this.api}/${id}/abrir`, {});
  }

  // 8. Solicitud de pre-cuenta (cambia mesa a color ámbar PIDIENDO_CUENTA)
  solicitarCuenta(id: number): Observable<Mesa> {
    return this.http.post<Mesa>(`${this.api}/${id}/solicitar-cuenta`, {});
  }

  // 9. Liberar mesa manualmente (regresa a color verde LIBRE)
  liberarMesa(id: number): Observable<Mesa> {
    return this.http.post<Mesa>(`${this.api}/${id}/liberar`, {});
  }

  // 10. Trasladar comanda activa de una mesa a otra mesa libre
  trasladarMesa(origenId: number, destinoId: number): Observable<void> {
    const params = new HttpParams()
      .set('origenId', origenId.toString())
      .set('destinoId', destinoId.toString());
    return this.http.post<void>(`${this.api}/trasladar`, null, { params });
  }

  // 11. Fusionar cuentas de dos mesas ocupadas (juntar mesas)
  fusionarMesas(origenId: number, destinoId: number): Observable<void> {
    const params = new HttpParams()
      .set('origenId', origenId.toString())
      .set('destinoId', destinoId.toString());
    return this.http.post<void>(`${this.api}/fusionar`, null, { params });
  }

  // 12. Habilitar o pausar autopedido QR de una mesa (solo Administrador)
  toggleQr(id: number, enabled: boolean): Observable<Mesa> {
    const params = new HttpParams().set('enabled', String(enabled));
    return this.http.patch<Mesa>(`${this.api}/${id}/qr-toggle`, null, { params });
  }

  // 13. Regenerar token QR de una mesa (solo Administrador)
  regenerateQr(id: number): Observable<Mesa> {
    return this.http.post<Mesa>(`${this.api}/${id}/qr-regenerate`, {});
  }
}
