import { PublicPaymentMethod } from './payment-method-setting.model';

export interface KioskCategoryItem {
  id: number;
  name: string;
  description: string | null;
  station: string;
}

export interface KioskProductItem {
  id: number;
  categoryId: number | null;
  name: string;
  price: number;
  stock: number;
}

export interface PublicKioskMenu {
  tableId: number;
  tableNumber: string;
  capacity: number;
  tableStatus: string;
  qrEnabled: boolean;
  activeSessionId: number | null;
  sessionStatus: string | null;
  assignedWaiterName: string | null;
  categories: KioskCategoryItem[];
  products: KioskProductItem[];
  paymentMethods: PublicPaymentMethod[];
}

export type QrPaymentMode = 'DIGITAL' | 'CASH' | 'MIXED';

export interface PublicKioskOrderPayload {
  items: { productId: number; quantity: number; notes?: string }[];
  paymentMode: QrPaymentMode;
  digitalChannel?: 'YAPE' | 'PLIN';
  digitalAmount?: number;
  cashAmount?: number;
  cashReceived?: number;
  payerName?: string;
  operationCode?: string;
  customerReference?: string;
}

export interface PublicKioskOrder {
  orderId: number;
  sessionId: number;
  orderStatus: string;
  paymentMode: QrPaymentMode;
  paymentStatus: string;
  digitalChannel: string | null;
  totalAmount: number;
  digitalAmount: number;
  cashAmount: number;
  assignedWaiterName: string | null;
  rejectionReason: string | null;
  createdAt: string;
  items: {
    productName: string;
    quantity: number;
    subtotal: number;
    notes: string | null;
    preparationStatus: string;
  }[];
}

export interface TableSession {
  id: number;
  tableId: number;
  tableNumber: string;
  assignedWaiterId: number | null;
  assignedWaiterName: string | null;
  assignedWaiterUsername?: string | null;
  status: 'WAITING_WAITER' | 'ACTIVE' | 'CLOSED' | string;
  openedAt: string;
  claimedAt: string | null;
  waitingMinutes: number;
  pendingQrOrdersCount: number;
  hasOpenPosOrder?: boolean;
  reservationId?: number | null;
  reservationCode?: string | null;
}

export interface WaiterOption {
  id: number;
  name: string;
}

export interface QrOrderSummary {
  reservationCredit?: number;
  requiresHandover: boolean;
  qrPaymentId: number;
  orderId: number;
  sessionId: number;
  tableId: number;
  tableNumber: string;
  sessionStatus: string;
  assignedWaiterId: number | null;
  assignedWaiterName: string | null;
  assignedWaiterUsername?: string | null;
  orderStatus: string;
  paymentMode: QrPaymentMode;
  paymentStatus: string;
  digitalChannel: string | null;
  totalAmount: number;
  digitalAmount: number;
  cashAmount: number;
  cashReceived: number | null;
  payerName: string | null;
  operationCode: string | null;
  receiptUrl: string | null;
  collectedByName: string | null;
  verifiedByName: string | null;
  rejectionReason: string | null;
  createdAt: string;
  waitingMinutes: number;
  items: {
    productName: string;
    quantity: number;
    subtotal: number;
    notes: string | null;
    preparationStatus: string;
  }[];
}
