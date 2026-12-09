import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { EditableNumber } from '../../directives/editable-number';
import { extraerErrorApi } from '../../models/api-error';
import {
  AvailableTable,
  BarEventResponse,
  ReservationGuestInput,
  ReservationResponse,
} from '../../models/reservation-door.model';
import { ReservationDoorService } from '../../services/reservation-door.service';

@Component({
  selector: 'app-event-landing',
  imports: [CommonModule, FormsModule, RouterLink, EditableNumber],
  templateUrl: './event-landing.html',
  styleUrl: './event-landing.css',
})
export class EventLanding implements OnInit {
  private route = inject(ActivatedRoute);
  private service = inject(ReservationDoorService);

  event = signal<BarEventResponse | null>(null);
  loading = signal(true);
  notFound = signal(false);

  // Formulario de reserva para el evento
  contactName = signal('');
  contactPhone = signal('');
  partySize = signal(2);
  zonePreference = signal('Salón Principal');
  selectedMesaId = signal<number | null>(null);
  notes = signal('');
  guests = signal<ReservationGuestInput[]>([
    { guestName: '', documentNumber: '', isHost: true },
    { guestName: '', documentNumber: '', isHost: false },
  ]);
  tables = signal<AvailableTable[]>([]);
  submitting = signal(false);
  errorMsg = signal<string | null>(null);
  createdPass = signal<ReservationResponse | null>(null);
  passQrDataUrl = signal<string | null>(null);

  readonly zones = ['Salón Principal', 'Terraza', 'Barra VIP'];

  bgStyle = computed(() => this.event()?.themeBgColor || '#121110');
  accentStyle = computed(() => this.event()?.themeAccentColor || '#e0482d');
  textStyle = computed(() => this.event()?.themeTextColor || '#f5f3ef');

  ngOnInit(): void {
    const id = Number(this.route.snapshot.paramMap.get('id'));
    if (!Number.isInteger(id) || id <= 0) {
      this.loading.set(false);
      this.notFound.set(true);
      return;
    }
    this.service.getPublicEvent(id).subscribe({
      next: (ev) => {
        this.event.set(ev);
        this.loading.set(false);
        this.notes.set(`Evento: ${ev.name}`);
        const dt = `${ev.eventDate}T${(ev.startTime || '20:00').slice(0, 5)}`;
        this.service.getAvailability(dt).subscribe({
          next: (res) => this.tables.set(res.tables),
          error: () => {},
        });
      },
      error: () => {
        this.loading.set(false);
        this.notFound.set(true);
      },
    });
  }

  onPartySizeChange(raw: number): void {
    const count = Math.max(1, Math.min(20, Number(raw) || 1));
    this.partySize.set(count);
    if (!this.tables().some((t) => t.id === this.selectedMesaId() && t.capacity >= count)) {
      this.selectedMesaId.set(null);
    }
    this.guests.update((list) => {
      const next = [...list];
      while (next.length < count) {
        next.push({ guestName: '', documentNumber: '', isHost: next.length === 0 });
      }
      return next.slice(0, count);
    });
  }

  syncHostName(name: string): void {
    const prev = this.contactName();
    this.contactName.set(name);
    this.guests.update((list) =>
      list.map((g, idx) => (idx === 0 && (!g.guestName || g.guestName === prev) ? { ...g, guestName: name, isHost: true } : g))
    );
  }

  updateGuest(index: number, field: 'guestName' | 'documentNumber', value: string): void {
    this.guests.update((list) => list.map((g, i) => (i === index ? { ...g, [field]: value } : g)));
  }

  submit(): void {
    const ev = this.event();
    if (!ev || this.submitting()) return;
    const name = this.contactName().trim();
    const phone = this.contactPhone().trim();
    if (!name || !phone) {
      this.errorMsg.set('Completa tu nombre y teléfono de contacto.');
      return;
    }
    const cleanGuests = this.guests().map((g, idx) => ({
      guestName: (idx === 0 && !g.guestName.trim() ? name : g.guestName).trim(),
      documentNumber: g.documentNumber?.trim() || undefined,
      isHost: idx === 0,
    }));
    if (cleanGuests.some((g) => !g.guestName)) {
      this.errorMsg.set('Completa el nombre de cada asistente.');
      return;
    }

    this.submitting.set(true);
    this.errorMsg.set(null);
    const dt = `${ev.eventDate}T${(ev.startTime || '20:00').slice(0, 5)}:00`.slice(0, 19);

    this.service
      .createPublicReservation({
        contactName: name,
        contactPhone: phone,
        reservationDateTime: dt,
        partySize: this.partySize(),
        mesaId: this.selectedMesaId(),
        zonePreference: this.zonePreference(),
        notes: this.notes().trim() || `Evento: ${ev.name}`,
        guests: cleanGuests,
      })
      .subscribe({
        next: async (res) => {
          this.submitting.set(false);
          this.createdPass.set(res);
          try {
            const QRCode = (await import('qrcode')).default;
            this.passQrDataUrl.set(await QRCode.toDataURL(res.qrToken, { width: 260, margin: 2 }));
          } catch {
            // Fallback sin imagen QR
          }
        },
        error: (err) => {
          this.submitting.set(false);
          this.errorMsg.set(extraerErrorApi(err, 'No se pudo registrar tu reserva para el evento.'));
        },
      });
  }

  resetForm(): void {
    this.createdPass.set(null);
    this.passQrDataUrl.set(null);
    this.errorMsg.set(null);
  }
}
