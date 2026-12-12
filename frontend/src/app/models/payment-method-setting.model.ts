// Configuración de los QRs oficiales de Yape/Plin del bar

export type DigitalChannel = 'YAPE' | 'PLIN';

// Vista de administración (GET /api/v1/payment-method-settings)
export interface PaymentMethodSetting {
  channel: DigitalChannel;
  holderName: string | null;
  phoneNumber: string | null;
  enabled: boolean;
  reservationsEnabled?: boolean;
  hasQrImage: boolean;
  // Ruta relativa a la API protegida (requiere JWT: se descarga como blob)
  qrImageUrl: string | null;
  updatedAt: string;
}

export interface PaymentMethodSettingRequest {
  holderName: string | null;
  phoneNumber: string | null;
  enabled: boolean;
  reservationsEnabled?: boolean;
}

// Vista pública del kiosco (GET /api/v1/public/payment-methods)
export interface PublicPaymentMethod {
  channel: DigitalChannel;
  holderName: string;
  phoneNumber: string;
  qrImageUrl: string;
}
