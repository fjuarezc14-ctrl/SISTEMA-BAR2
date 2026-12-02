import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  DigitalChannel,
  PaymentMethodSetting,
  PaymentMethodSettingRequest,
  PublicPaymentMethod,
} from '../models/payment-method-setting.model';

/**
 * Cliente HTTP de los QRs oficiales de Yape/Plin (administración y lectura pública del kiosco).
 */
@Injectable({ providedIn: 'root' })
export class PaymentMethodSettingService {
  private http = inject(HttpClient);
  private api = `${environment.apiUrl}/v1/payment-method-settings`;
  private publicApi = `${environment.apiUrl}/v1/public/payment-methods`;

  list(): Observable<PaymentMethodSetting[]> {
    return this.http.get<PaymentMethodSetting[]>(this.api);
  }

  update(channel: DigitalChannel, req: PaymentMethodSettingRequest): Observable<PaymentMethodSetting> {
    return this.http.put<PaymentMethodSetting>(`${this.api}/${channel}`, req);
  }

  // multipart/form-data con el campo "file" (el navegador fija el boundary del Content-Type)
  uploadQrImage(channel: DigitalChannel, file: Blob, fileName: string): Observable<PaymentMethodSetting> {
    const form = new FormData();
    form.append('file', file, fileName);
    return this.http.post<PaymentMethodSetting>(`${this.api}/${channel}/qr-image`, form);
  }

  listPublic(): Observable<PublicPaymentMethod[]> {
    return this.http.get<PublicPaymentMethod[]>(this.publicApi);
  }
}
