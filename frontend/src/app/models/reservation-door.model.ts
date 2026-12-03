export interface AvailableTable {
  id: number;
  tableNumber: string;
  capacity: number;
  available: boolean;
}

export interface PublicReservationAvailability {
  requestedDateTime: string;
  tables: AvailableTable[];
}

export interface ReservationGuestInput {
  guestName: string;
  documentNumber?: string;
  isHost: boolean;
}

export interface PublicReservationPayload {
  contactName: string;
  contactPhone: string;
  reservationDateTime: string;
  partySize: number;
  mesaId: number | null;
  zonePreference?: string;
  notes?: string;
  guests: ReservationGuestInput[];
}

export interface ReservationGuestView {
  id: number;
  guestName: string;
  documentNumber: string | null;
  isHost: boolean;
  checkedIn: boolean;
  checkedInAt: string | null;
}

export interface ReservationResponse {
  id: number;
  reservationCode: string;
  qrToken: string;
  contactName: string;
  contactPhone: string;
  reservationDateTime: string;
  partySize: number;
  mesaId: number | null;
  tableNumber: string | null;
  zonePreference: string | null;
  notes: string | null;
  status: string;
  graceMinutes: number;
  checkedInCount: number;
  createdAt: string;
  guests: ReservationGuestView[];
}

export interface TicketTierView {
  id: number;
  name: string;
  price: number;
  totalQuota: number;
  soldCount: number;
  availableQuota: number;
  active: boolean;
}

export interface BarEventResponse {
  id: number;
  name: string;
  description: string | null;
  eventDate: string;
  startTime: string;
  endTime: string | null;
  maxCapacity: number;
  currentAttendance: number;
  status: 'UPCOMING' | 'ACTIVE' | 'CLOSED' | 'CANCELLED' | string;
  tiers: TicketTierView[];
}

export interface BarEventCreatePayload {
  name: string;
  description?: string;
  eventDate: string;
  startTime: string;
  endTime?: string;
  maxCapacity: number;
  tiers: { name: string; price: number; totalQuota: number }[];
}

export interface IssueTicketsPayload {
  tierId: number;
  quantity: number;
  attendeeName?: string;
  attendeeDni?: string;
  paymentMethod?: 'EFECTIVO' | 'YAPE' | 'PLIN' | 'TARJETA';
  cashReceived?: number;
  operationReference?: string;
  admitImmediately: boolean;
}

export interface IssuedTicketResponse {
  id: number;
  eventId: number;
  eventName: string;
  tierName: string;
  price: number;
  ticketCode: string;
  qrToken: string;
  attendeeName: string | null;
  attendeeDni: string | null;
  status: 'VALID' | 'USED' | 'CANCELLED' | string;
  issuedAt: string;
  usedAt: string | null;
  scannedByName: string | null;
}

export interface ScanTicketResponse {
  admitted: boolean;
  message: string;
  ticket: IssuedTicketResponse;
  currentAttendance: number;
  maxCapacity: number;
}
