import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { environment } from '../../environments/environment';

export interface WaiterShift {
  id: number;
  status: 'OPEN' | 'PENDING_HANDOVER' | 'HANDED_OVER' | 'FORCE_CLOSED' | 'CLOSED';
  openedAt: string;
  closedAt: string | null;
  openingFloat: number;
  countedCash: number | null;
  difference: number | null;
}

export interface WaiterShiftView {
  shift: WaiterShift | null;
  sales: { count: number; total: number; byMethod: Record<string, number>; mixedTotal: number };
  orders: { orderId: number; tableNumber: string; collectedAt: string }[];
}

export interface PendingWaiterHandover {
  id: number;
  waiterName: string;
  closedAt: string;
  countedCash: number;
  difference: number;
}

@Injectable({ providedIn: 'root' })
export class WaiterShiftService {
  private readonly http = inject(HttpClient);
  private readonly api = `${environment.apiUrl}/v1/waiter-shifts`;

  pendingHandovers() {
    return this.http.get<PendingWaiterHandover[]>(`${this.api}/pending-handover`);
  }

  receive(id: number, note: string) {
    return this.http.post<WaiterShift>(`${this.api}/${id}/receive`, { note });
  }

  current() {
    return this.http.get<WaiterShiftView>(`${this.api}/me`);
  }

  open(openingFloat = 0) {
    return this.http.post<WaiterShift>(`${this.api}/open`, { openingFloat });
  }

  close(id: number, countedCash: number, denominations: Record<string, number>) {
    return this.http.post<WaiterShift>(`${this.api}/${id}/close`, { countedCash, denominations });
  }
}
