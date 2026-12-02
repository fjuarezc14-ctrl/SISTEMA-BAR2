import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  CashRegisterCreateRequest,
  CashRegisterStatus,
  CashRegisterUpdateRequest,
  ConsolidatedSummary,
} from '../models/cash-register.model';

/**
 * Cliente HTTP del módulo Multicaja: cajas, disponibilidad y Consolidado General.
 */
@Injectable({ providedIn: 'root' })
export class CashRegisterService {
  private http = inject(HttpClient);
  private api = `${environment.apiUrl}/v1/cash-registers`;

  // Cajas con su ocupación actual (includeInactive solo aplica para el Administrador)
  list(includeInactive = false): Observable<CashRegisterStatus[]> {
    const params = new HttpParams().set('includeInactive', includeInactive);
    return this.http.get<CashRegisterStatus[]>(this.api, { params });
  }

  create(req: CashRegisterCreateRequest): Observable<CashRegisterStatus> {
    return this.http.post<CashRegisterStatus>(this.api, req);
  }

  update(id: number, req: CashRegisterUpdateRequest): Observable<CashRegisterStatus> {
    return this.http.put<CashRegisterStatus>(`${this.api}/${id}`, req);
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${this.api}/${id}`);
  }

  // Fechas en formato ISO local yyyy-MM-dd (inclusive)
  consolidatedSummary(from: string, to: string): Observable<ConsolidatedSummary> {
    const params = new HttpParams().set('from', from).set('to', to);
    return this.http.get<ConsolidatedSummary>(`${this.api}/consolidated-summary`, { params });
  }
}
