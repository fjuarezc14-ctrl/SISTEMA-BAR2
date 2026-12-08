import { CashRegister } from './cash-register.model';
import { Usuario } from './usuario.model';

export type EstadoTurnoCaja = 'ABIERTO' | 'CERRADO';

export interface AperturaCajaRequest {
  fondoInicial: number;
  // Multicaja: caja donde se abre el turno (opcional: el backend usa la primera caja física libre)
  cashRegisterId?: number;
  denominations?: Record<string, number>;
  openingNote?: string;
  adminPin?: string;
}

export interface OpeningChecklist {
  suggestedOpeningFloat: number | null;
  openingTolerance: number;
  previousShift: { id: number; closedAt: string; cashierName: string; countedCash: number | null } | null;
  warnings: string[];
}

export interface CierreCajaRequest {
  conteoEfectivoCiego: number;
  // Confirmación explícita para cerrar con cuentas aún sin cobrar
  forzarCierre?: boolean;
  // Solo Administrador: cierre del turno de otro cajero (ej. turno abandonado)
  shiftId?: number;
}

// GET /api/v1/caja/hay-turno-abierto
export interface EstadoTurnoOperador {
  doorShiftOpen?: boolean;
  // El operador autenticado tiene turno propio abierto
  abierto: boolean;
  // Alguna caja del local está operando
  anyShiftOpen: boolean;
}

// GET /api/v1/caja/resumen-pendientes
export interface ResumenPendientesCaja {
  mesasAbiertas: number;
  ventasRapidasPendientes: number;
  detalleCuentas: string[];
}

export interface TurnoCaja {
  id: number;
  usuario: Pick<Usuario, 'id' | 'nombreCompleto' | 'username'> | Usuario;
  // Multicaja: caja donde opera el turno (null solo en datos antiguos sin migrar)
  cashRegister?: CashRegister | null;
  fechaApertura: string;
  fechaCierre?: string;
  fondoInicial: number;
  // null para roles distintos de Admin mientras el turno está abierto (arqueo ciego)
  totalEfectivoSistema: number | null;
  efectivoEsperado?: number | null;
  totalYapeSistema: number | null;
  totalTarjetaSistema: number | null;
  conteoEfectivoCiego?: number;
  diferencia?: number;
  estado: EstadoTurnoCaja | string;
}
