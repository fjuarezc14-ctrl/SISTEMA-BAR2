import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  BarEventCreatePayload,
  BarEventResponse,
  DoorTableAvailability,
  DoorStatus,
  PaymentDestination,
  IssuedTicketResponse,
  IssueTicketsPayload,
  PublicReservationAvailability,
  PublicReservationPayload,
  ReservationDateBlockConfig,
  ReservationGuestInput,
  ReservationPolicySummary,
  ReservationResponse,
  ReservationZoneConfig,
  ScanTicketResponse,
} from '../models/reservation-door.model';

/**
 * Servicio para Reservas Web públicas, Eventos y Control de Puerta / Entradas QR.
 */
@Injectable({ providedIn: 'root' })
export class ReservationDoorService {
  private http = inject(HttpClient);
  private publicResApi = `${environment.apiUrl}/v1/public/reservations`;
  private eventsApi = `${environment.apiUrl}/v1/events`;
  private doorApi = `${environment.apiUrl}/v1/door`;
  private configApi = `${environment.apiUrl}/v1/admin/reservation-config`;

  // --- Público (Reservas Web sin WhatsApp) ---
  getAvailability(dateTime?: string, partySize?: number): Observable<PublicReservationAvailability> {
    let params = new HttpParams();
    if (dateTime) params = params.set('dateTime', dateTime);
    if (partySize != null) params = params.set('partySize', String(partySize));
    return this.http.get<PublicReservationAvailability>(`${this.publicResApi}/availability`, { params });
  }

  createPublicReservation(payload: PublicReservationPayload): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(this.publicResApi, payload);
  }

  reservationMethods() {
    return this.http.get<PaymentDestination[]>(this.publicResApi + '/payment-methods');
  }

  checkout(reference: string) {
    return this.http.get<ReservationResponse>(this.publicResApi + '/checkout/' + encodeURIComponent(reference));
  }

  uploadReceipt(reference: string, channel: string, file: File) {
    const form = new FormData();
    form.append('channel', channel);
    form.append('file', file);
    return this.http.post<ReservationResponse>(
      this.publicResApi + '/checkout/' + encodeURIComponent(reference) + '/receipt', form);
  }

  doorStatus() {
    return this.http.get<DoorStatus>(this.doorApi + '/status');
  }

  paymentQueue() {
    return this.http.get<ReservationResponse[]>(this.doorApi + '/payments');
  }

  reviewPayment(r: ReservationResponse, action: string, detail: string) {
    return this.http.post<ReservationResponse>(this.doorApi + '/payments/' + r.id,
      { action, detail, receiptUploadedAt: r.receiptUploadedAt });
  }

  private override(reason?: string): Record<string, string> {
    return reason?.trim() ? { 'X-Door-Reason': encodeURIComponent(reason.trim()) } : {};
  }

  getPublicPass(token: string): Observable<ReservationResponse> {
    return this.http.get<ReservationResponse>(`${this.publicResApi}/${encodeURIComponent(token)}`);
  }

  lookupPublicPass(code: string, phone: string): Observable<ReservationResponse> {
    const params = new HttpParams().set('code', code.trim()).set('phone', phone.trim());
    return this.http.get<ReservationResponse>(`${this.publicResApi}/lookup`, { params });
  }

  cancelPublicReservation(token: string): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(`${this.publicResApi}/${encodeURIComponent(token)}/cancel`, {});
  }

  updatePublicGuests(token: string, guests: ReservationGuestInput[]): Observable<ReservationResponse> {
    return this.http.put<ReservationResponse>(`${this.publicResApi}/${encodeURIComponent(token)}/guests`, { guests });
  }

  listPublicEvents(): Observable<BarEventResponse[]> {
    return this.http.get<BarEventResponse[]>(`${environment.apiUrl}/v1/public/events`);
  }

  getPublicEvent(id: number): Observable<BarEventResponse> {
    return this.http.get<BarEventResponse>(`${environment.apiUrl}/v1/public/events/${id}`);
  }

  // --- Eventos y Tarifas ---
  listEvents(): Observable<BarEventResponse[]> {
    return this.http.get<BarEventResponse[]>(this.eventsApi);
  }

  createEvent(payload: BarEventCreatePayload): Observable<BarEventResponse> {
    return this.http.post<BarEventResponse>(this.eventsApi, payload);
  }

  updateEventStatus(eventId: number, status: string): Observable<BarEventResponse> {
    const params = new HttpParams().set('status', status);
    return this.http.patch<BarEventResponse>(`${this.eventsApi}/${eventId}/status`, null, { params });
  }

  updateEvent(eventId: number, payload: Omit<BarEventCreatePayload, 'tiers'>): Observable<BarEventResponse> {
    return this.http.put<BarEventResponse>(`${this.eventsApi}/${eventId}`, payload);
  }

  saveTier(eventId: number, tierId: number | null, payload: BarEventCreatePayload['tiers'][number]): Observable<BarEventResponse> {
    const url = `${this.eventsApi}/${eventId}/tiers`;
    return tierId === null
      ? this.http.post<BarEventResponse>(url, payload)
      : this.http.put<BarEventResponse>(`${url}/${tierId}`, payload);
  }

  updateTierStatus(eventId: number, tierId: number, active: boolean): Observable<BarEventResponse> {
    const params = new HttpParams().set('active', active);
    return this.http.patch<BarEventResponse>(`${this.eventsApi}/${eventId}/tiers/${tierId}/status`, null, { params });
  }

  deleteTier(eventId: number, tierId: number): Observable<BarEventResponse> {
    return this.http.delete<BarEventResponse>(`${this.eventsApi}/${eventId}/tiers/${tierId}`);
  }

  // --- Control de Puerta: Check-in de Reservas y Entradas QR ---
  searchDoorReservations(query?: string, includeInactive = false): Observable<ReservationResponse[]> {
    let params = new HttpParams();
    if (query?.trim()) params = params.set('query', query.trim());
    if (includeInactive) params = params.set('includeInactive', 'true');
    return this.http.get<ReservationResponse[]>(`${this.doorApi}/reservations`, { params });
  }

  createDoorReservation(payload: PublicReservationPayload): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(`${this.doorApi}/reservations`, payload);
  }

  getDoorTableAvailability(dateTime?: string, excludeReservationId?: number): Observable<DoorTableAvailability> {
    let params = new HttpParams();
    if (dateTime) params = params.set('dateTime', dateTime);
    if (excludeReservationId != null) params = params.set('excludeReservationId', excludeReservationId);
    return this.http.get<DoorTableAvailability>(`${this.doorApi}/reservations/tables`, { params });
  }

  checkInGuest(reservationId: number, guestId: number, reason?: string): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/guests/${guestId}/check-in`,
      {}, { headers: this.override(reason) }
    );
  }

  checkInAllGuests(reservationId: number, reason?: string): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/check-in-all`,
      {}, { headers: this.override(reason) }
    );
  }

  addReservationGuest(reservationId: number, guest: ReservationGuestInput): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/guests`,
      guest
    );
  }

  reassignReservationTables(reservationId: number, mesaIds: number[]): Observable<ReservationResponse> {
    return this.http.patch<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/table`,
      { mesaId: mesaIds[0] ?? null, mesaIds }
    );
  }

  approveReservation(
    reservationId: number,
    mesaIds?: number[],
    minConsumption?: number | null
  ): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/approve`,
      { mesaIds: mesaIds && mesaIds.length > 0 ? mesaIds : null, minConsumption: minConsumption ?? null }
    );
  }

  // --- Configuración de Reservas (Admin) ---
  getReservationPolicy(): Observable<ReservationPolicySummary> {
    return this.http.get<ReservationPolicySummary>(`${this.configApi}/policy`);
  }

  updateReservationPolicy(policy: ReservationPolicySummary): Observable<ReservationPolicySummary> {
    return this.http.put<ReservationPolicySummary>(`${this.configApi}/policy`, policy);
  }

  listReservationZones(): Observable<ReservationZoneConfig[]> {
    return this.http.get<ReservationZoneConfig[]>(`${this.configApi}/zones`);
  }

  createReservationZone(zone: Omit<ReservationZoneConfig, 'id'>): Observable<ReservationZoneConfig> {
    return this.http.post<ReservationZoneConfig>(`${this.configApi}/zones`, zone);
  }

  updateReservationZone(id: number, zone: Omit<ReservationZoneConfig, 'id'>): Observable<ReservationZoneConfig> {
    return this.http.put<ReservationZoneConfig>(`${this.configApi}/zones/${id}`, zone);
  }

  deleteReservationZone(id: number): Observable<void> {
    return this.http.delete<void>(`${this.configApi}/zones/${id}`);
  }

  listDateBlocks(): Observable<ReservationDateBlockConfig[]> {
    return this.http.get<ReservationDateBlockConfig[]>(`${this.configApi}/blocks`);
  }

  createDateBlock(payload: { blockDate: string; zoneId: number | null; reason: string }): Observable<ReservationDateBlockConfig> {
    return this.http.post<ReservationDateBlockConfig>(`${this.configApi}/blocks`, payload);
  }

  deleteDateBlock(id: number): Observable<void> {
    return this.http.delete<void>(`${this.configApi}/blocks/${id}`);
  }

  markReservationNoShow(reservationId: number): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(`${this.doorApi}/reservations/${reservationId}/no-show`, {});
  }

  findReservationPass(tokenOrCode: string, reason?: string): Observable<ReservationResponse[]> {
    const params = new HttpParams().set('tokenOrCode', tokenOrCode);
    return this.http.get<ReservationResponse[]>(`${this.doorApi}/reservations/lookup`, { params, headers: this.override(reason) });
  }

  cancelReservation(reservationId: number): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(`${this.doorApi}/reservations/${reservationId}/cancel`, {});
  }

  listRecentTickets(): Observable<IssuedTicketResponse[]> {
    return this.http.get<IssuedTicketResponse[]>(`${this.doorApi}/tickets`);
  }

  issueTickets(payload: IssueTicketsPayload, reason?: string): Observable<IssuedTicketResponse[]> {
    return this.http.post<IssuedTicketResponse[]>(`${this.doorApi}/tickets/issue`, payload, { headers: this.override(reason) });
  }

  scanTicket(tokenOrCode: string, reason?: string): Observable<ScanTicketResponse> {
    return this.http.post<ScanTicketResponse>(`${this.doorApi}/tickets/scan`, { tokenOrCode }, { headers: this.override(reason) });
  }
}
