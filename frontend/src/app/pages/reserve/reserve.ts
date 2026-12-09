import { EditableNumber } from '../../directives/editable-number';
import { CommonModule } from '@angular/common';
import { Component, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { FormsModule } from '@angular/forms';
import { extraerErrorApi } from '../../models/api-error';
import {
  AvailableTable,
  ReservationGuestInput,
  ReservationResponse,
} from '../../models/reservation-door.model';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { TemaService } from '../../services/tema.service';

@Component({
  selector: 'app-reserve',
  imports: [EditableNumber, CommonModule, FormsModule],
  templateUrl: './reserve.html',
  styleUrl: './reserve.css',
})
export class Reserve implements OnInit, OnDestroy {
  private service = inject(ReservationDoorService);
  protected tema = inject(TemaService);

  contactName = signal<string>('');
  contactPhone = signal<string>('');
  reservationDateTime = signal<string>(this.defaultDateTime());
  partySize = signal<number>(2);
  selectedMesaId = signal<number | null>(null);
  zonePreference = signal<string>('Salón Principal');
  notes = signal<string>('');
  guests = signal<ReservationGuestInput[]>([
    { guestName: '', documentNumber: '', isHost: true },
    { guestName: '', documentNumber: '', isHost: false },
  ]);

  tables = signal<AvailableTable[]>([]);
  private availabilityRequest?: Subscription;
  availabilityError = signal(false);
  qrError = signal(false);
  loadingTables = signal<boolean>(false);
  submitting = signal<boolean>(false);
  errorMsg = signal<string | null>(null);

  readonly zones = [
    { id: 'Salón Principal', icon: '🍸', desc: 'Cerca a la barra y pista' },
    { id: 'Terraza', icon: '🌿', desc: 'Ambiente abierto y fresco' },
    { id: 'Barra VIP', icon: '✨', desc: 'Boxes privados y vista preferencial' },
  ];
  readonly occasions = ['Cumpleaños', 'After Office', 'Aniversario', 'Celebración'];

  // Pase QR generado tras confirmar la reserva
  createdPass = signal<ReservationResponse | null>(null);
  passQrDataUrl = signal<string | null>(null);

  ngOnInit(): void {
    this.loadAvailability();
  }

  applyOccasion(occasion: string): void {
    this.notes.set(occasion);
  }

  scrollTo(elementId: string): void {
    document.getElementById(elementId)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  private defaultDateTime(): string {
    const d = new Date(Date.now() + 2 * 60 * 60 * 1000);
    d.setMinutes(0, 0, 0);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:00`;
  }

  ngOnDestroy(): void {
    this.availabilityRequest?.unsubscribe();
  }

  loadAvailability(): void {
    this.availabilityRequest?.unsubscribe();
    this.tables.set([]);
    this.selectedMesaId.set(null);
    this.availabilityError.set(false);
    this.loadingTables.set(true);
    this.availabilityRequest = this.service.getAvailability(this.reservationDateTime()).subscribe({
      next: (res) => {
        this.tables.set(res.tables);

        this.loadingTables.set(false);
      },
      error: () => {
        this.loadingTables.set(false);
        this.availabilityError.set(true);
      },
    });
  }

  onDateTimeChange(val: string): void {
    this.reservationDateTime.set(val);
    this.loadAvailability();
  }

  onPartySizeChange(raw: number): void {
    const count = Math.max(1, Math.min(20, Number(raw) || 1));
    this.partySize.set(count);
    if (!this.tables().some(t => t.id === this.selectedMesaId() && t.capacity >= count)) {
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
    const anterior = this.contactName();
    this.contactName.set(name);
    this.guests.update((list) =>
      list.map((g, idx) => (idx === 0 && (!g.guestName || g.guestName === anterior) ? { ...g, guestName: name, isHost: true } : g))
    );
  }

  updateGuest(index: number, field: 'guestName' | 'documentNumber', value: string): void {
    this.guests.update((list) =>
      list.map((g, i) => (i === index ? { ...g, [field]: value } : g))
    );
  }

  submit(): void {
    if (this.submitting()) return;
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
      this.errorMsg.set('Completa el nombre de cada asistente en la lista.');
      return;
    }

    this.submitting.set(true);
    this.errorMsg.set(null);

    this.service
      .createPublicReservation({
        contactName: name,
        contactPhone: phone,
        reservationDateTime: `${this.reservationDateTime()}:00`.slice(0, 19),
        partySize: this.partySize(),
        mesaId: this.selectedMesaId(),
        zonePreference: this.zonePreference(),
        notes: this.notes().trim() || undefined,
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
            this.qrError.set(true);
          }
        },
        error: (err) => {
          this.submitting.set(false);
          this.errorMsg.set(extraerErrorApi(err, 'No se pudo registrar tu reserva.'));
        },
      });
  }

  printPass(): void {
    window.print();
  }

  newReservation(): void {
    this.qrError.set(false);
    this.createdPass.set(null);
    this.passQrDataUrl.set(null);
    this.errorMsg.set(null);
    this.loadAvailability();
  }
}
