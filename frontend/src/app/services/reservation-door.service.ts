import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  BarEventCreatePayload,
  BarEventResponse,
  DoorTableAvailability,
  IssuedTicketResponse,
  IssueTicketsPayload,
  PublicReservationAvailability,
  PublicReservationPayload,
  ReservationGuestInput,
  ReservationResponse,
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

  // --- Público (Reservas Web sin WhatsApp) ---
  getAvailability(dateTime?: string): Observable<PublicReservationAvailability> {
    let params = new HttpParams();
    if (dateTime) params = params.set('dateTime', dateTime);
    return this.http.get<PublicReservationAvailability>(`${this.publicResApi}/availability`, { params });
  }

  createPublicReservation(payload: PublicReservationPayload): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(this.publicResApi, payload);
  }

  getPublicPass(token: string): Observable<ReservationResponse> {
    return this.http.get<ReservationResponse>(`${this.publicResApi}/${encodeURIComponent(token)}`);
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

  checkInGuest(reservationId: number, guestId: number): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/guests/${guestId}/check-in`,
      {}
    );
  }

  checkInAllGuests(reservationId: number): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/check-in-all`,
      {}
    );
  }

  addReservationGuest(reservationId: number, guest: ReservationGuestInput): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/guests`,
      guest
    );
  }

  reassignReservationTable(reservationId: number, mesaId: number): Observable<ReservationResponse> {
    return this.http.patch<ReservationResponse>(
      `${this.doorApi}/reservations/${reservationId}/table`,
      { mesaId }
    );
  }

  markReservationNoShow(reservationId: number): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(`${this.doorApi}/reservations/${reservationId}/no-show`, {});
  }

  findReservationPass(tokenOrCode: string): Observable<ReservationResponse[]> {
    const params = new HttpParams().set('tokenOrCode', tokenOrCode);
    return this.http.get<ReservationResponse[]>(`${this.doorApi}/reservations/lookup`, { params });
  }

  cancelReservation(reservationId: number): Observable<ReservationResponse> {
    return this.http.post<ReservationResponse>(`${this.doorApi}/reservations/${reservationId}/cancel`, {});
  }

  listRecentTickets(): Observable<IssuedTicketResponse[]> {
    return this.http.get<IssuedTicketResponse[]>(`${this.doorApi}/tickets`);
  }

  issueTickets(payload: IssueTicketsPayload): Observable<IssuedTicketResponse[]> {
    return this.http.post<IssuedTicketResponse[]>(`${this.doorApi}/tickets/issue`, payload);
  }

  scanTicket(tokenOrCode: string): Observable<ScanTicketResponse> {
    return this.http.post<ScanTicketResponse>(`${this.doorApi}/tickets/scan`, { tokenOrCode });
  }
}
