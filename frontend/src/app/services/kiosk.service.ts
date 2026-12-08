import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  PublicKioskMenu,
  PublicKioskOrder,
  PublicKioskOrderPayload,
} from '../models/kiosk.model';

/**
 * Servicio público (sin JWT) para el kiosco de autopedido por QR en mesa.
 */
@Injectable({ providedIn: 'root' })
export class KioskService {
  private http = inject(HttpClient);
  private api = `${environment.apiUrl}/v1/public/kiosk`;

  enterTable(tableQrToken: string): Observable<{ sessionToken: string; tableNumber: string }> {
    return this.http.post<{ sessionToken: string; tableNumber: string }>(
      `${this.api}/entry/${encodeURIComponent(tableQrToken)}`,
      {}
    );
  }

  loadMenuBySession(sessionToken: string): Observable<PublicKioskMenu> {
    return this.http.get<PublicKioskMenu>(`${this.api}/s/${encodeURIComponent(sessionToken)}`);
  }

  listOrdersBySession(sessionToken: string): Observable<PublicKioskOrder[]> {
    return this.http.get<PublicKioskOrder[]>(`${this.api}/s/${encodeURIComponent(sessionToken)}/orders`);
  }

  placeOrderBySession(
    sessionToken: string,
    payload: PublicKioskOrderPayload
  ): Observable<PublicKioskOrder> {
    const form = new FormData();
    form.append('order', new Blob([JSON.stringify(payload)], { type: 'application/json' }));
    return this.http.post<PublicKioskOrder>(`${this.api}/s/${encodeURIComponent(sessionToken)}/orders`, form);
  }

  loadMenu(qrToken: string): Observable<PublicKioskMenu> {
    return this.http.get<PublicKioskMenu>(`${this.api}/${encodeURIComponent(qrToken)}`);
  }

  listOrders(qrToken: string): Observable<PublicKioskOrder[]> {
    return this.http.get<PublicKioskOrder[]>(`${this.api}/${encodeURIComponent(qrToken)}/orders`);
  }

  placeOrder(
    qrToken: string,
    payload: PublicKioskOrderPayload,
    receiptFile: File | null
  ): Observable<PublicKioskOrder> {
    const form = new FormData();
    form.append('order', new Blob([JSON.stringify(payload)], { type: 'application/json' }));
    if (receiptFile) {
      form.append('receipt', receiptFile, receiptFile.name);
    }
    return this.http.post<PublicKioskOrder>(`${this.api}/${encodeURIComponent(qrToken)}/orders`, form);
  }

  /**
   * Comprime la captura del voucher en el navegador mediante <canvas> para que pese <= 300 KB
   * y suba rápido incluso con señal 4G débil dentro del local.
   */
  async compressReceiptImage(file: File, maxBytes = 300 * 1024): Promise<File> {
    if (file.size <= maxBytes && ['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
      return file;
    }

    const bitmap = await this.loadImage(file);
    const maxDim = 1280;
    const scale = Math.min(1, maxDim / Math.max(bitmap.width, bitmap.height));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(bitmap.width * scale));
    canvas.height = Math.max(1, Math.round(bitmap.height * scale));
    const ctx = canvas.getContext('2d');
    if (!ctx) {
      throw new Error('No se pudo comprimir la captura');
    }
    for (;;) {
      ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
      for (const quality of [0.84, 0.72, 0.60, 0.48]) {
        const blob = await this.canvasToJpeg(canvas, quality);
        if (blob.size <= maxBytes) {
          return new File([blob], 'voucher.jpg', { type: 'image/jpeg' });
        }
      }
      if (canvas.width === 1 && canvas.height === 1) {
        throw new Error('La captura supera el tamaño permitido');
      }
      canvas.width = Math.max(1, Math.floor(canvas.width * 0.75));
      canvas.height = Math.max(1, Math.floor(canvas.height * 0.75));
    }
  }

  private loadImage(file: File): Promise<HTMLImageElement> {
    return new Promise((resolve, reject) => {
      const url = URL.createObjectURL(file);
      const img = new Image();
      img.onload = () => {
        URL.revokeObjectURL(url);
        resolve(img);
      };
      img.onerror = (err) => {
        URL.revokeObjectURL(url);
        reject(new Error('No se pudo cargar la imagen del comprobante.', { cause: err }));
      };
      img.src = url;
    });
  }

  private canvasToJpeg(canvas: HTMLCanvasElement, quality: number): Promise<Blob> {
    return new Promise((resolve, reject) => {
      canvas.toBlob(
        (b) => (b ? resolve(b) : reject(new Error('No se pudo comprimir la captura'))),
        'image/jpeg',
        quality
      );
    });
  }
}
