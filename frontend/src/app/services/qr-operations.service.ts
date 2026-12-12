import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { QrOrderSummary, TableSession, WaiterOption } from '../models/kiosk.model';

/**
 * Servicio autenticado para Mozos y Caja:
 * bolsa de sesiones de mesa, reclamo atómico y verificación/liquidación de órdenes QR.
 */
@Injectable({ providedIn: 'root' })
export class QrOperationsService {
  private http = inject(HttpClient);
  private sessionsApi = `${environment.apiUrl}/v1/table-sessions`;
  private ordersApi = `${environment.apiUrl}/v1/qr-orders`;

  listSessions(): Observable<TableSession[]> {
    return this.listActiveSessions();
  }

  listActiveSessions(): Observable<TableSession[]> {
    return this.http.get<TableSession[]>(`${this.sessionsApi}/active`);
  }

  listWaiters(): Observable<WaiterOption[]> {
    return this.http.get<WaiterOption[]>(`${this.sessionsApi}/waiters`);
  }

  claimSession(sessionId: number): Observable<TableSession> {
    return this.http.post<TableSession>(`${this.sessionsApi}/${sessionId}/claim`, {});
  }

  reassignSession(sessionId: number, waiterId: number): Observable<TableSession> {
    const params = new HttpParams().set('waiterId', String(waiterId));
    return this.http.post<TableSession>(`${this.sessionsApi}/${sessionId}/reassign`, null, { params });
  }

  closeSession(sessionId: number): Observable<TableSession> {
    return this.http.post<TableSession>(`${this.sessionsApi}/${sessionId}/close`, {});
  }

  listPendingOrders(): Observable<QrOrderSummary[]> {
    return this.http.get<QrOrderSummary[]>(`${this.ordersApi}/pending`);
  }

  getOrder(qrPaymentId: number): Observable<QrOrderSummary> {
    return this.http.get<QrOrderSummary>(`${this.ordersApi}/${qrPaymentId}`);
  }

  settleInPos(
    qrPaymentId: number,
    pagos: import('../models/pago.model').ItemPagoRequest[],
    comprobante?: {
      tipoComprobante?: string | null;
      documentoCliente?: string | null;
      nombreCliente?: string | null;
      direccionCliente?: string | null;
    },
  ): Observable<QrOrderSummary> {
    return this.http.post<QrOrderSummary>(`${this.ordersApi}/${qrPaymentId}/settle-pos`, {
      pagos,
      ...(comprobante ?? {}),
    });
  }

  verifyDigital(qrPaymentId: number): Observable<QrOrderSummary> {
    return this.http.post<QrOrderSummary>(`${this.ordersApi}/${qrPaymentId}/verify-digital`, {});
  }

  collectCash(qrPaymentId: number): Observable<QrOrderSummary> {
    return this.http.post<QrOrderSummary>(`${this.ordersApi}/${qrPaymentId}/collect-cash`, {});
  }

  settleCash(qrPaymentId: number): Observable<QrOrderSummary> {
    return this.http.post<QrOrderSummary>(`${this.ordersApi}/${qrPaymentId}/settle-cash`, {});
  }

  rejectOrder(qrPaymentId: number, reason: string): Observable<QrOrderSummary> {
    return this.http.post<QrOrderSummary>(`${this.ordersApi}/${qrPaymentId}/reject`, { reason });
  }
}
