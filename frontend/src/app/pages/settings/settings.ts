import { EditableNumber } from '../../directives/editable-number';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink, RouterLinkActive } from '@angular/router';
import { map } from 'rxjs/operators';
import { extraerErrorApi } from '../../models/api-error';
import { CashRegisterStatus } from '../../models/cash-register.model';
import { DigitalChannel, PaymentMethodSetting } from '../../models/payment-method-setting.model';
import { CashRegisterService } from '../../services/cash-register.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PaymentMethodSettingService } from '../../services/payment-method-setting.service';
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
  private secureImage = inject(SecureImageService);
  private notif = inject(NotificacionService);
  private route = inject(ActivatedRoute);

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

  ngOnInit(): void {
    this.loadRegisters();
    this.loadPaymentSettings();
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
          forms[s.channel] = { holderName: s.holderName ?? '', phoneNumber: s.phoneNumber ?? '', enabled: s.enabled };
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
    this.paymentService.update(channel, { holderName, phoneNumber, enabled: form.enabled }).subscribe({
      next: (saved) => {
        this.saving.set(false);
        this.replaceSetting(saved);
        this.notif.mostrar(`${channel} ${saved.enabled ? 'habilitado' : 'guardado (deshabilitado)'}.`);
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
    this.patchPaymentForm(saved.channel, { enabled: saved.enabled, holderName: saved.holderName ?? '', phoneNumber: saved.phoneNumber ?? '' });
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
}
