import { EditableNumber } from '../../directives/editable-number';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink, RouterLinkActive } from '@angular/router';
import { map } from 'rxjs/operators';
import { extraerErrorApi } from '../../models/api-error';
import { CashRegisterStatus } from '../../models/cash-register.model';
import { DigitalChannel, PaymentMethodSetting } from '../../models/payment-method-setting.model';
import {
  checkoutPrice,
  ReservationDateBlockConfig,
  ReservationPolicySummary,
  ReservationZoneConfig,
} from '../../models/reservation-door.model';
import { CashRegisterService } from '../../services/cash-register.service';
import { BusinessProfile, BusinessProfileService } from '../../services/business-profile.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PaymentMethodSettingService } from '../../services/payment-method-setting.service';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { SecureImageService } from '../../services/secure-image.service';

import { SETTINGS_SECTIONS, SettingsSection } from './settings-sections';

// Reglas espejo del backend (validación temprana en el cliente; el servidor vuelve a validar)
const REGISTER_CODE_PATTERN = /^[A-Za-z0-9][A-Za-z0-9 -]{1,18}[A-Za-z0-9]$/;
const PERU_MOBILE_PATTERN = /^9\d{8}$/;
const HOLDER_NAME_PATTERN = /^[\p{L}][\p{L} .'-]{1,79}$/u;
const ALLOWED_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
const MAX_IMAGE_BYTES = 3 * 1024 * 1024;

interface RegisterForm {
  id: number | null;
  code: string;
  name: string;
  location: string;
  virtualChannel: boolean;
  active: boolean;
  suggestedOpeningFloat: number | null;
  openingTolerance: number | null;
}

interface PaymentForm {
  holderName: string;
  phoneNumber: string;
  enabled: boolean;
  reservationsEnabled?: boolean;
}

const emptyRegisterForm = (): RegisterForm => ({ id: null, code: '', name: '', location: '', virtualChannel: false, active: true, suggestedOpeningFloat: null, openingTolerance: 5 });

/**
 * Configuración del negocio (solo Administrador):
 *  - /settings/cash-registers: cajas del local (Multicaja).
 *  - /settings/payment-methods: QRs oficiales de Yape y Plin que verá el cliente en el kiosco.
 */
@Component({
  selector: 'app-settings',
  imports: [EditableNumber, DatePipe, FormsModule, RouterLink, RouterLinkActive],
  templateUrl: './settings.html',
  styleUrl: './settings.css',
})
export class Settings implements OnInit, OnDestroy {
  private cashRegisterService = inject(CashRegisterService);
  private paymentService = inject(PaymentMethodSettingService);
  private reservationService = inject(ReservationDoorService);
  private secureImage = inject(SecureImageService);
  private notif = inject(NotificacionService);
  private route = inject(ActivatedRoute);
  private http = inject(HttpClient);
  private businessProfileService = inject(BusinessProfileService);

  devResetEnabled = signal<boolean>(false);
  showResetModal = signal<boolean>(false);
  resettingDemo = signal<boolean>(false);

  showBusinessModal = signal<boolean>(false);
  savingBusiness = signal<boolean>(false);
  businessForm = signal<BusinessProfile>({
    businessName: 'TAITA DISCO',
    ruc: '20608912345',
    address: 'Av. Principal 456 - Lima',
    phone: '',
    receiptFooter: '¡Gracias por tu visita a TAITA DISCO!',
  });

  // La sección activa la define la URL: sobrevive a recargas y al botón Atrás
  private sectionParam = toSignal(this.route.paramMap.pipe(map((p) => p.get('section'))), { initialValue: null });
  section = computed<SettingsSection>(() => {
    const s = this.sectionParam();
    return SETTINGS_SECTIONS.includes(s as SettingsSection) ? (s as SettingsSection) : 'cash-registers';
  });

  // --- Cajas ---
  registers = signal<CashRegisterStatus[]>([]);
  loadingRegisters = signal<boolean>(false);
  registerForm = signal<RegisterForm | null>(null);
  registerToDelete = signal<CashRegisterStatus | null>(null);
  saving = signal<boolean>(false);
  activeRegisters = computed(() => this.registers().filter((r) => r.active).length);

  // --- Pagos digitales ---
  protected readonly channels: readonly DigitalChannel[] = ['YAPE', 'PLIN'];
  paymentSettings = signal<PaymentMethodSetting[]>([]);
  paymentForms = signal<Record<DigitalChannel, PaymentForm>>({
    YAPE: { holderName: '', phoneNumber: '', enabled: false },
    PLIN: { holderName: '', phoneNumber: '', enabled: false },
  });
  qrPreviews = signal<Partial<Record<DigitalChannel, string>>>({});
  uploadingChannel = signal<DigitalChannel | null>(null);

  // --- Reservas y Zonas ---
  protected readonly weekDays = [
    { key: 'MONDAY', label: 'Lun' },
    { key: 'TUESDAY', label: 'Mar' },
    { key: 'WEDNESDAY', label: 'Mié' },
    { key: 'THURSDAY', label: 'Jue' },
    { key: 'FRIDAY', label: 'Vie' },
    { key: 'SATURDAY', label: 'Sáb' },
    { key: 'SUNDAY', label: 'Dom' },
  ] as const;

  policyForm = signal<ReservationPolicySummary>({
    autoConfirmMaxPartySize: 8,
    maxPartySize: 40,
    defaultGraceMinutes: 30,
    defaultPricingNotice: 'Reserva sin costo · Solo el consumo que realicen',
    dressCodeText: 'Sport elegante · No gorras, no sandalias, no shorts ni ropa deportiva',
    entryRulesText: 'Portar DNI físico obligatorio (No menores de edad, +18)',
    birthdayPerkText: 'Si celebras un cumpleaños, indícalo para coordinar un detalle especial',
    openDays: ['FRIDAY', 'SATURDAY'],
    openingTime: '21:30',
    paymentHoldMinutes: 15, refundDeadlineHours: 0, doorToleranceMinutes: 30,
    arrivalCutoffTime: '23:00',
    noShowPolicyText: 'Si no llegan hasta la hora límite, la mesa será liberada para otro cliente.',
  });
  reservationZones = signal<ReservationZoneConfig[]>([]);
  zoneForm = signal<Omit<ReservationZoneConfig, 'id'> & { id: number | null }>({
    id: null,
    name: '',
    icon: '🍸',
    description: '',
    minConsumption: 0,
    paymentMode: 'NONE', depositType: 'FIXED', depositValue: 0, tablePrice: 0, paymentKind: 'CONSUMABLE',
    requiresApproval: false,
    active: true,
    displayOrder: 1,
  });
  showZoneModal = signal<boolean>(false);
  dateBlocks = signal<ReservationDateBlockConfig[]>([]);
  newBlockDate = signal<string>(new Date().toISOString().slice(0, 10));
  newBlockZoneId = signal<number | null>(null);
  newBlockReason = signal<string>('Evento privado');

  ngOnInit(): void {
    this.loadRegisters();
    this.loadPaymentSettings();
    this.loadReservationConfig();
    this.http.get<{ enabled: boolean }>('/api/v1/dev/reset-enabled').subscribe({
      next: (res) => this.devResetEnabled.set(!!res?.enabled),
      error: () => this.devResetEnabled.set(false),
    });
    this.businessProfileService.refresh().subscribe({
      next: (bp) => this.businessForm.set({ ...bp }),
      error: () => {},
    });
  }

  openBusinessModal(): void {
    this.businessForm.set({ ...this.businessProfileService.profile() });
    this.showBusinessModal.set(true);
  }

  patchBusinessForm(patch: Partial<BusinessProfile>): void {
    this.businessForm.update((f) => ({ ...f, ...patch }));
  }

  saveBusinessProfile(): void {
    this.savingBusiness.set(true);
    this.businessProfileService.update(this.businessForm()).subscribe({
      next: (saved) => {
        this.savingBusiness.set(false);
        this.businessForm.set({ ...saved });
        this.showBusinessModal.set(false);
        this.notif.mostrar('Datos del establecimiento guardados.');
      },
      error: (e) => {
        this.savingBusiness.set(false);
        this.notif.mostrar(extraerErrorApi(e, 'No se pudo guardar el establecimiento.') ?? 'No se pudo guardar el establecimiento.', 'error');
      },
    });
  }

  confirmDevReset(): void {
    this.resettingDemo.set(true);
    this.http.post<{ message: string }>('/api/v1/dev/reset-operations', {}).subscribe({
      next: (res) => {
        this.resettingDemo.set(false);
        this.showResetModal.set(false);
        this.notif.mostrar(res?.message || 'Registros operativos reiniciados.');
        this.loadRegisters();
      },
      error: (e) => {
        this.resettingDemo.set(false);
        this.notif.mostrar(extraerErrorApi(e, 'No se pudieron reiniciar los datos.') ?? 'No se pudieron reiniciar los datos.', 'error');
      },
    });
  }

  ngOnDestroy(): void {
    // Libera las Object URLs de las vistas previas para no retener memoria
    Object.values(this.qrPreviews()).forEach((url) => this.secureImage.revoke(url));
  }

  // ---------------------------------------------------------------------------------------------
  // Cajas
  // ---------------------------------------------------------------------------------------------

  loadRegisters(): void {
    this.loadingRegisters.set(true);
    this.cashRegisterService.list(true).subscribe({
      next: (list) => {
        this.registers.set(list);
        this.loadingRegisters.set(false);
      },
      error: (e) => {
        this.loadingRegisters.set(false);
        const msg = extraerErrorApi(e, 'No se pudieron cargar las cajas.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  newRegister(): void {
    this.registerForm.set(emptyRegisterForm());
  }

  editRegister(r: CashRegisterStatus): void {
    this.registerForm.set({
      id: r.id,
      code: r.code,
      name: r.name,
      location: r.location ?? '',
      virtualChannel: r.virtualChannel,
      active: r.active,
      suggestedOpeningFloat: r.suggestedOpeningFloat ?? null,
      openingTolerance: r.openingTolerance ?? 5,
    });
  }

  patchRegisterForm(patch: Partial<RegisterForm>): void {
    this.registerForm.update((f) => (f ? { ...f, ...patch } : f));
  }

  saveRegister(): void {
    const form = this.registerForm();
    if (!form || this.saving()) return;
    const name = form.name.trim();
    const code = form.code.trim();
    if (form.id === null && !REGISTER_CODE_PATTERN.test(code)) {
      this.notif.mostrar('El código solo admite letras, números y guiones (3 a 20 caracteres).');
      return;
    }
    if (name.length < 3 || name.length > 60) {
      this.notif.mostrar('El nombre debe tener entre 3 y 60 caracteres.');
      return;
    }
    const validAmount = (value: number) => Number.isFinite(value) && value >= 0 &&
      value <= 99999999.99 && Math.abs(value * 100 - Math.round(value * 100)) < 0.00001;
    if (form.id !== null && (form.openingTolerance === null || !validAmount(form.openingTolerance) ||
        (form.suggestedOpeningFloat !== null && !validAmount(form.suggestedOpeningFloat)))) {
      this.notif.mostrar('Ingresa un fondo y una tolerancia válidos, con hasta dos decimales.');
      return;
    }
    const location = form.location.trim() || null;
    this.saving.set(true);
    const request$ =
      form.id === null
        ? this.cashRegisterService.create({ code, name, location, virtualChannel: form.virtualChannel })
        : this.cashRegisterService.update(form.id, {
            name, location, virtualChannel: form.virtualChannel, active: form.active,
            suggestedOpeningFloat: form.suggestedOpeningFloat,
            openingTolerance: form.openingTolerance ?? 5,
          });
    request$.subscribe({
      next: (saved) => {
        this.saving.set(false);
        this.registerForm.set(null);
        this.notif.mostrar(`Caja ${saved.code} guardada.`);
        this.loadRegisters();
      },
      error: (e) => {
        this.saving.set(false);
        const msg = extraerErrorApi(e, 'No se pudo guardar la caja.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  toggleActive(r: CashRegisterStatus): void {
    if (this.saving()) return;
    this.saving.set(true);
    this.cashRegisterService
      .update(r.id, { name: r.name, location: r.location ?? null, virtualChannel: r.virtualChannel, active: !r.active })
      .subscribe({
        next: (saved) => {
          this.saving.set(false);
          this.notif.mostrar(`Caja ${saved.code} ${saved.active ? 'activada' : 'desactivada'}.`);
          this.loadRegisters();
        },
        error: (e) => {
          this.saving.set(false);
          const msg = extraerErrorApi(e, 'No se pudo cambiar el estado de la caja.');
          if (msg) this.notif.mostrar(msg);
        },
      });
  }

  confirmDelete(): void {
    const r = this.registerToDelete();
    if (!r || this.saving()) return;
    this.saving.set(true);
    this.cashRegisterService.delete(r.id).subscribe({
      next: () => {
        this.saving.set(false);
        this.registerToDelete.set(null);
        this.notif.mostrar(`Caja ${r.code} eliminada.`);
        this.loadRegisters();
      },
      error: (e) => {
        this.saving.set(false);
        this.registerToDelete.set(null);
        const msg = extraerErrorApi(e, 'No se pudo eliminar la caja.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // ---------------------------------------------------------------------------------------------
  // Yape / Plin
  // ---------------------------------------------------------------------------------------------

  loadPaymentSettings(): void {
    this.paymentService.list().subscribe({
      next: (list) => {
        this.paymentSettings.set(list);
        const forms = { ...this.paymentForms() };
        for (const s of list) {
          forms[s.channel] = { holderName: s.holderName ?? '', phoneNumber: s.phoneNumber ?? '', enabled: s.enabled, reservationsEnabled: s.reservationsEnabled };
          this.loadQrPreview(s);
        }
        this.paymentForms.set(forms);
      },
      error: (e) => {
        const msg = extraerErrorApi(e, 'No se pudo cargar la configuración de pagos digitales.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  patchPaymentForm(channel: DigitalChannel, patch: Partial<PaymentForm>): void {
    this.paymentForms.update((forms) => ({ ...forms, [channel]: { ...forms[channel], ...patch } }));
  }

  savePaymentSetting(channel: DigitalChannel): void {
    const form = this.paymentForms()[channel];
    const holderName = form.holderName.trim().replace(/\s+/g, ' ') || null;
    const phoneNumber = form.phoneNumber.replace(/\D/g, '') || null;
    if (holderName && !HOLDER_NAME_PATTERN.test(holderName)) {
      this.notif.mostrar('El nombre del titular solo admite letras y espacios.');
      return;
    }
    if (phoneNumber && !PERU_MOBILE_PATTERN.test(phoneNumber)) {
      this.notif.mostrar('El celular debe tener 9 dígitos y empezar con 9.');
      return;
    }
    this.saving.set(true);
    this.paymentService.update(channel, { holderName, phoneNumber, enabled: form.enabled, reservationsEnabled: !!form.reservationsEnabled }).subscribe({
      next: (saved) => {
        this.saving.set(false);
        this.replaceSetting(saved);
        this.notif.mostrar(`${channel} ${saved.enabled || saved.reservationsEnabled ? 'habilitado' : 'guardado (deshabilitado)'}.`);
      },
      error: (e) => {
        this.saving.set(false);
        const msg = extraerErrorApi(e, `No se pudo guardar ${channel}.`);
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  onQrSelected(channel: DigitalChannel, event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = ''; // Permite volver a elegir el mismo archivo
    if (!file) return;
    if (!ALLOWED_IMAGE_TYPES.includes(file.type)) {
      this.notif.mostrar('Formato no permitido: usa una imagen JPG, PNG o WEBP.');
      return;
    }
    if (file.size > MAX_IMAGE_BYTES) {
      this.notif.mostrar('La imagen supera el tamaño máximo de 3 MB.');
      return;
    }
    this.uploadingChannel.set(channel);
    this.paymentService.uploadQrImage(channel, file, file.name).subscribe({
      next: (saved) => {
        this.uploadingChannel.set(null);
        this.replaceSetting(saved);
        this.notif.mostrar(`QR de ${channel} actualizado.`);
      },
      error: (e) => {
        this.uploadingChannel.set(null);
        const msg = e?.status === 413 ? 'La imagen supera el tamaño máximo permitido.' : extraerErrorApi(e, 'No se pudo subir el QR.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  settingOf(channel: DigitalChannel): PaymentMethodSetting | undefined {
    return this.paymentSettings().find((s) => s.channel === channel);
  }

  private replaceSetting(saved: PaymentMethodSetting): void {
    this.paymentSettings.update((list) => list.map((s) => (s.channel === saved.channel ? saved : s)));
    this.patchPaymentForm(saved.channel, { enabled: saved.enabled, reservationsEnabled: saved.reservationsEnabled, holderName: saved.holderName ?? '', phoneNumber: saved.phoneNumber ?? '' });
    this.loadQrPreview(saved);
  }

  // Vista previa del QR protegida por JWT (blob → Object URL)
  private loadQrPreview(setting: PaymentMethodSetting): void {
    if (!setting.qrImageUrl) return;
    this.secureImage.loadObjectUrl(setting.qrImageUrl).subscribe({
      next: (url) => {
        const previous = this.qrPreviews()[setting.channel];
        this.qrPreviews.update((p) => ({ ...p, [setting.channel]: url }));
        this.secureImage.revoke(previous);
      },
      error: () => this.notif.mostrar(`No se pudo mostrar la vista previa del QR de ${setting.channel}.`),
    });
  }

  // ---------------------------------------------------------------------------------------------
  // Reservas, Zonas y Cierres por fecha
  // ---------------------------------------------------------------------------------------------

  loadReservationConfig(): void {
    this.reservationService.getReservationPolicy().subscribe({
      next: (p) => this.policyForm.set(p),
    });
    this.reservationService.listReservationZones().subscribe({
      next: (z) => this.reservationZones.set(z),
    });
    this.reservationService.listDateBlocks().subscribe({
      next: (b) => this.dateBlocks.set(b),
    });
  }

  patchPolicy(patch: Partial<ReservationPolicySummary>): void {
    this.policyForm.update((p) => ({ ...p, ...patch }));
  }

  isOpenDay(dayKey: string): boolean {
    return (this.policyForm().openDays ?? []).includes(dayKey);
  }

  formatTime12h(hhmm?: string | null): string {
    if (!hhmm || !hhmm.includes(':')) return hhmm ?? '';
    const [hStr, mStr] = hhmm.split(':');
    const h = Number(hStr);
    const m = Number(mStr);
    if (Number.isNaN(h) || Number.isNaN(m)) return hhmm;
    const suffix = h >= 12 ? 'PM' : 'AM';
    const hour12 = h % 12 === 0 ? 12 : h % 12;
    return `${hour12}:${String(m).padStart(2, '0')} ${suffix}`;
  }

  openDaysPreviewLabel(): string {
    const fullNames: Record<string, string> = {
      MONDAY: 'Lunes',
      TUESDAY: 'Martes',
      WEDNESDAY: 'Miércoles',
      THURSDAY: 'Jueves',
      FRIDAY: 'Viernes',
      SATURDAY: 'Sábado',
      SUNDAY: 'Domingo',
    };
    const days = (this.policyForm().openDays ?? []).map((k) => fullNames[k]).filter(Boolean);
    if (days.length === 0) return 'Sin días activos';
    return days.join(', ');
  }

  toggleOpenDay(dayKey: string): void {
    const current = this.policyForm().openDays ?? [];
    const next = current.includes(dayKey)
      ? current.filter((d) => d !== dayKey)
      : [...current, dayKey];
    this.patchPolicy({ openDays: next });
  }

  savePolicy(): void {
    const form = this.policyForm();
    if (!form.openDays || form.openDays.length === 0) {
      this.notif.mostrar('Selecciona al menos un día de atención para la discoteca.');
      return;
    }
    if (form.whatsappContactPhone && !/^[1-9][0-9]{7,14}$/.test(form.whatsappContactPhone)) {
      this.notif.mostrar('Ingresa de 8 a 15 dígitos con código de país, sin espacios ni signo +.');
      return;
    }
    if (!form.openingTime || !form.arrivalCutoffTime) {
      this.notif.mostrar('Define la hora de apertura y la hora límite de llegada.');
      return;
    }
    this.saving.set(true);
    this.reservationService.updateReservationPolicy(form).subscribe({
      next: (saved) => {
        this.policyForm.set(saved);
        this.saving.set(false);
        this.notif.mostrar('Reglas de reservas actualizadas.');
      },
      error: (e) => {
        this.saving.set(false);
        this.notif.mostrar(extraerErrorApi(e, 'No se pudo guardar las reglas de reservas.') ?? 'No se pudo guardar las reglas de reservas.');
      },
    });
  }

  openNewZone(): void {
    this.zoneForm.set({
      id: null,
      name: '',
      icon: '🏛️',
      description: '',
      minConsumption: 0,
      paymentMode: 'NONE', depositType: 'FIXED', depositValue: 0, tablePrice: 0, paymentKind: 'CONSUMABLE',
      requiresApproval: false,
      active: true,
      displayOrder: this.reservationZones().length + 1,
    });
    this.showZoneModal.set(true);
  }

  openEditZone(z: ReservationZoneConfig): void {
    this.zoneForm.set({ ...z });
    this.showZoneModal.set(true);
  }

  patchZoneForm(patch: Partial<Omit<ReservationZoneConfig, 'id'> & { id: number | null }>): void {
    this.zoneForm.update((f) => ({ ...f, ...patch }));
  }

  readonly checkoutPrice = checkoutPrice;

  saveZone(): void {
    const f = this.zoneForm();
    if (!f.name.trim()) return;
    if (f.paymentMode && f.paymentMode !== 'NONE' &&
        (checkoutPrice(f) <= 0 || checkoutPrice(f) > (f.tablePrice ?? 0)
          || (f.paymentMode === 'DEPOSIT' && f.depositType === 'PERCENT' && (f.depositValue ?? 0) > 100))) {
      this.notif.mostrar('Revisa el precio y el adelanto. El pago debe estar entre S/ 0.01 y el precio de mesa.');
      return;
    }
    this.saving.set(true);
    const payload: Omit<ReservationZoneConfig, 'id'> = {
      name: f.name.trim(),
      icon: f.icon.trim() || '🍸',
      description: f.description?.trim() || '',
      minConsumption: Number(f.minConsumption) || 0,
      paymentMode: f.paymentMode, depositType: f.depositType, depositValue: Number(f.depositValue) || 0,
      tablePrice: Number(f.tablePrice) || 0, paymentKind: f.paymentKind,
      requiresApproval: f.paymentMode === 'NONE' && f.requiresApproval,
      active: f.active,
      displayOrder: Number(f.displayOrder) || 0,
    };
    const req$ = f.id != null
      ? this.reservationService.updateReservationZone(f.id, payload)
      : this.reservationService.createReservationZone(payload);
    req$.subscribe({
      next: () => {
        this.saving.set(false);
        this.showZoneModal.set(false);
        this.loadReservationConfig();
        this.notif.mostrar('Zona de reserva guardada.');
      },
      error: (e) => {
        this.saving.set(false);
        this.notif.mostrar(extraerErrorApi(e, 'No se pudo guardar la zona.') ?? 'No se pudo guardar la zona.');
      },
    });
  }

  addDateBlock(): void {
    if (!this.newBlockDate() || !this.newBlockReason().trim()) return;
    this.saving.set(true);
    this.reservationService.createDateBlock({
      blockDate: this.newBlockDate(),
      zoneId: this.newBlockZoneId(),
      reason: this.newBlockReason().trim(),
    }).subscribe({
      next: (created) => {
        this.dateBlocks.update((list) => [...list, created]);
        this.saving.set(false);
        if (created.affectedReservations && created.affectedReservations > 0) {
          this.notif.mostrar(
            `Fecha bloqueada. Atención: hay ${created.affectedReservations} reserva(s) activa(s) en esa fecha.`,
            'aviso'
          );
        } else {
          this.notif.mostrar('Fecha bloqueada para reservas.');
        }
      },
      error: (e) => {
        this.saving.set(false);
        this.notif.mostrar(extraerErrorApi(e, 'No se pudo crear el bloqueo.') ?? 'No se pudo crear el bloqueo.');
      },
    });
  }

  removeDateBlock(id: number): void {
    this.saving.set(true);
    this.reservationService.deleteDateBlock(id).subscribe({
      next: () => {
        this.dateBlocks.update((list) => list.filter((b) => b.id !== id));
        this.saving.set(false);
        this.notif.mostrar('Bloqueo eliminado.');
      },
      error: (e) => {
        this.saving.set(false);
        this.notif.mostrar(extraerErrorApi(e, 'No se pudo eliminar el bloqueo.') ?? 'No se pudo eliminar el bloqueo.');
      },
    });
  }
}
