// Modelos del módulo Multicaja (GET/POST/PUT /api/v1/cash-registers)

// Caja tal como viaja embebida en un turno (TurnoCaja.cashRegister)
export interface CashRegister {
  id: number;
  code: string;
  name: string;
  location?: string | null;
  virtualChannel: boolean;
  active: boolean;
  createdAt?: string;
  suggestedOpeningFloat?: number | null;
  openingTolerance?: number;
}

// Caja con su disponibilidad (quién la opera y desde cuándo); sin montos (arqueo ciego)
export interface CashRegisterStatus extends CashRegister {
  systemRegister: boolean;
  occupied: boolean;
  currentShiftId: number | null;
  currentCashierName: string | null;
  currentShiftOpenedAt: string | null;
}

export interface CashRegisterCreateRequest {
  code: string;
  name: string;
  location?: string | null;
  virtualChannel?: boolean;
}

export interface CashRegisterUpdateRequest {
  name: string;
  location?: string | null;
  virtualChannel: boolean;
  active: boolean;
  suggestedOpeningFloat?: number | null;
  openingTolerance?: number;
}

// Métodos de pago siempre presentes en los totales del consolidado
export type PaymentMethodKey = 'EFECTIVO' | 'YAPE' | 'PLIN' | 'TARJETA';
export type TotalsByMethod = Record<PaymentMethodKey, number>;

export interface ShiftSummary {
  shiftId: number;
  cashierName: string;
  status: 'OPEN' | 'CLOSED';
  openedAt: string;
  closedAt: string | null;
  openingFloat: number;
  openingDifference: number | null;
  salesCount: number;
  totalsByMethod: TotalsByMethod;
  total: number;
  expectedCash: number;
  countedCash: number | null;
  difference: number | null;
}

export interface RegisterSummary {
  registerId: number;
  code: string;
  name: string;
  virtualChannel: boolean;
  active: boolean;
  status: 'OPEN' | 'CLOSED' | 'IDLE';
  currentCashierName: string | null;
  currentShiftOpenedAt: string | null;
  shiftsCount: number;
  salesCount: number;
  totalsByMethod: TotalsByMethod;
  total: number;
  expectedCashInDrawer: number;
  cashDifference: number;
  shifts: ShiftSummary[];
}

// GET /api/v1/cash-registers/consolidated-summary?from=yyyy-MM-dd&to=yyyy-MM-dd
export interface ConsolidatedSummary {
  from: string;
  to: string;
  generatedAt: string;
  openRegisters: number;
  salesCount: number;
  totalsByMethod: TotalsByMethod;
  grandTotal: number;
  totalCashDifference: number;
  registers: RegisterSummary[];
  waiterCashOnHand: {
    shiftId: number;
    waiterName: string;
    status: 'OPEN' | 'PENDING_HANDOVER';
    cashOnHand: number;
  }[];
  receivedHandovers: {
    id: number;
    waiterShiftId: number;
    waiterName: string;
    cashierName: string;
    registerCode: string | null;
    receivedAt: string;
    amount: number;
    difference: number;
  }[];
}

export const PAYMENT_METHOD_KEYS: readonly PaymentMethodKey[] = ['EFECTIVO', 'YAPE', 'PLIN', 'TARJETA'];
