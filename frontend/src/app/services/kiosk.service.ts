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
    const width = Math.max(1, Math.round(bitmap.width * scale));
    const height = Math.max(1, Math.round(bitmap.height * scale));

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    if (!ctx) {
      return file;
    }
    ctx.drawImage(bitmap, 0, 0, width, height);

    let quality = 0.84;
    let blob = await this.canvasToJpeg(canvas, quality);
    while (blob.size > maxBytes && quality > 0.4) {
      quality -= 0.12;
      blob = await this.canvasToJpeg(canvas, quality);
    }

    return new File([blob], 'voucher.jpg', { type: 'image/jpeg' });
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
