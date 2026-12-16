import { HttpClient } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';

export interface BusinessProfile {
  businessName: string;
  ruc: string;
  address: string;
  phone: string;
  receiptFooter: string;
  waiterPersonalShiftEnabled?: boolean;
  kitchenEnabled?: boolean;
}

const DEFAULT_PROFILE: BusinessProfile = {
  businessName: 'TAITA DISCO',
  ruc: '20608912345',
  address: 'Av. Principal 456 - Lima',
  phone: '',
  receiptFooter: '¡Gracias por tu visita a TAITA DISCO!',
  waiterPersonalShiftEnabled: false,
  kitchenEnabled: false,
};

@Injectable({ providedIn: 'root' })
export class BusinessProfileService {
  private http = inject(HttpClient);
  private loaded = false;

  profile = signal<BusinessProfile>(DEFAULT_PROFILE);

  ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.refresh().subscribe({ error: () => { this.loaded = false; } });
  }

  refresh(): Observable<BusinessProfile> {
    return this.http.get<BusinessProfile>('/api/v1/business-profile').pipe(
      tap((p) => {
        if (p) this.profile.set(p);
      }),
    );
  }

  update(payload: BusinessProfile): Observable<BusinessProfile> {
    return this.http.put<BusinessProfile>('/api/v1/business-profile', payload).pipe(
      tap((p) => {
        if (p) this.profile.set(p);
      }),
    );
  }
}
