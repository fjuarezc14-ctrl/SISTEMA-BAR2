import { EditableNumber } from '../../directives/editable-number';
import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { environment } from '../../../environments/environment';
import {
  KioskProductItem,
  PublicKioskMenu,
  PublicKioskOrder,
  PublicKioskOrderPayload,
  QrPaymentMode,
} from '../../models/kiosk.model';
import { PublicPaymentMethod } from '../../models/payment-method-setting.model';
import { KioskService } from '../../services/kiosk.service';
import { TemaService } from '../../services/tema.service';

interface CartLine {
  product: KioskProductItem;
  quantity: number;
  notes: string;
}

@Component({
  selector: 'app-kiosk',
  imports: [EditableNumber, CommonModule, FormsModule],
  templateUrl: './kiosk.html',
  styleUrl: './kiosk.css',
})
export class Kiosk implements OnInit, OnDestroy {
  private route = inject(ActivatedRoute);
  private kioskService = inject(KioskService);
  protected tema = inject(TemaService);

  qrToken = '';
  loading = signal<boolean>(true);
  loadError = signal<string | null>(null);
  menu = signal<PublicKioskMenu | null>(null);
  orders = signal<PublicKioskOrder[]>([]);

  activeTab = signal<'MENU' | 'ORDERS'>('MENU');
  selectedCategoryId = signal<number | null>(null);
  searchTerm = signal<string>('');
  cart = signal<CartLine[]>([]);

  // Modal de detalle/nota de producto y Checkout
  editingNotesProductId = signal<number | null>(null);
  checkoutOpen = signal<boolean>(false);
  submitting = signal<boolean>(false);
  submitError = signal<string | null>(null);
  submitSuccess = signal<string | null>(null);

  // Campos de pago
  paymentMode = signal<QrPaymentMode>('DIGITAL');
  digitalChannel = signal<'YAPE' | 'PLIN'>('YAPE');
  digitalAmount = signal<number>(0);
  cashReceived = signal<number | null>(null);
  payerName = signal<string>('');
  operationCode = signal<string>('');
  customerReference = signal<string>('');
  receiptFile = signal<File | null>(null);
  receiptPreviewUrl = signal<string | null>(null);
  compressingImage = signal<boolean>(false);
  phoneCopyLabel = signal('Copiar');
  private phoneCopyTimer?: ReturnType<typeof setTimeout>;

  readonly quickNotes = ['Sin hielo', 'Bien helada', 'Poco dulce', 'Sin limón'];
  private pollTimer?: ReturnType<typeof setInterval>;

  filteredProducts = computed(() => {
    const m = this.menu();
    if (!m) return [];
    const catId = this.selectedCategoryId();
    const term = this.searchTerm().trim().toLowerCase();
    return m.products.filter((p) => {
      const matchCat = catId === null || p.categoryId === catId;
      const matchTerm = !term || p.name.toLowerCase().includes(term);
      return matchCat && matchTerm;
    });
  });

  cartCount = computed(() => this.cart().reduce((acc, l) => acc + l.quantity, 0));
  cartTotal = computed(() =>
    this.cart().reduce((acc, l) => acc + Number(l.product.price) * l.quantity, 0)
  );

  enabledChannels = computed<PublicPaymentMethod[]>(() => this.menu()?.paymentMethods ?? []);

  selectedChannelInfo = computed<PublicPaymentMethod | null>(() => {
    const channels = this.enabledChannels();
    return channels.find((c) => c.channel === this.digitalChannel()) ?? channels[0] ?? null;
  });

  mixedCashAmount = computed(() => {
    const total = this.cartTotal();
    const dig = Number(this.digitalAmount() || 0);
    return Math.max(0, Math.round((total - dig) * 100) / 100);
  });

  ngOnInit(): void {
    this.qrToken = this.route.snapshot.paramMap.get('qrToken') ?? '';
    this.loadKioskData();
    this.pollTimer = setInterval(() => {
      if (document.visibilityState === 'visible') {
        this.refreshOrdersAndSession();
      }
    }, 6000);
  }

  ngOnDestroy(): void {
    if (this.pollTimer) {
      clearInterval(this.pollTimer);
    }
    const prev = this.receiptPreviewUrl();
    if (prev) URL.revokeObjectURL(prev);
  }

  loadKioskData(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.kioskService.loadMenu(this.qrToken).subscribe({
      next: (data) => {
        this.menu.set(data);
        if (data.paymentMethods.length > 0) {
          this.digitalChannel.set(data.paymentMethods[0].channel);
        } else {
          this.paymentMode.set('CASH');
        }
        this.loading.set(false);
        this.refreshOrders();
      },
      error: (err) => {
        this.loading.set(false);
        this.loadError.set(err?.error?.message ?? 'No se pudo cargar la carta para esta mesa.');
      },
    });
  }

  private refreshOrdersAndSession(): void {
    if (!this.qrToken || this.loading()) return;
    this.kioskService.loadMenu(this.qrToken).subscribe({
      next: (data) => this.menu.set(data),
    });
    this.refreshOrders();
  }

  refreshOrders(): void {
    if (!this.qrToken) return;
    this.kioskService.listOrders(this.qrToken).subscribe({
      next: (list) => this.orders.set(list),
    });
  }

  qtyInCart(productId: number): number {
    return this.cart().find((l) => l.product.id === productId)?.quantity ?? 0;
  }

  notesInCart(productId: number): string {
    return this.cart().find((l) => l.product.id === productId)?.notes ?? '';
  }

  addToCart(product: KioskProductItem): void {
    const current = this.cart();
    const existing = current.find((l) => l.product.id === product.id);
    if (existing) {
      if (existing.quantity >= product.stock) return;
      this.cart.set(
        current.map((l) =>
          l.product.id === product.id ? { ...l, quantity: l.quantity + 1 } : l
        )
      );
    } else {
      this.cart.set([...current, { product, quantity: 1, notes: '' }]);
    }
  }

  removeFromCart(productId: number): void {
    const current = this.cart();
    const existing = current.find((l) => l.product.id === productId);
    if (!existing) return;
    if (existing.quantity <= 1) {
      this.cart.set(current.filter((l) => l.product.id !== productId));
      if (this.editingNotesProductId() === productId) {
        this.editingNotesProductId.set(null);
      }
    } else {
      this.cart.set(
        current.map((l) =>
          l.product.id === productId ? { ...l, quantity: l.quantity - 1 } : l
        )
      );
    }
  }

  setLineNotes(productId: number, notes: string): void {
    this.cart.set(
      this.cart().map((l) => (l.product.id === productId ? { ...l, notes } : l))
    );
  }

  appendQuickNote(productId: number, chip: string): void {
    const current = this.notesInCart(productId).trim();
    if (current.toLowerCase().includes(chip.toLowerCase())) return;
    const next = current ? `${current}, ${chip}` : chip;
    this.setLineNotes(productId, next.slice(0, 150));
  }

  openCheckout(): void {
    if (this.cartCount() === 0) return;
    this.submitError.set(null);
    this.submitSuccess.set(null);
    const total = this.cartTotal();
    if (this.enabledChannels().length === 0 && this.paymentMode() !== 'CASH') {
      this.paymentMode.set('CASH');
    }
    this.digitalAmount.set(Math.round((total / 2) * 100) / 100);
    this.cashReceived.set(total);
    this.checkoutOpen.set(true);
  }

  closeCheckout(): void {
    if (this.submitting()) return;
    this.checkoutOpen.set(false);
  }

  resolveQrImageUrl(relativeOrApiUrl: string | null): string {
    if (!relativeOrApiUrl) return '';
    if (relativeOrApiUrl.startsWith('http')) return relativeOrApiUrl;
    const base = environment.apiUrl.replace(/\/api$/, '');
    return `${base}${relativeOrApiUrl}`;
  }

  async copyPhone(phone: string | null): Promise<void> {
    if (!phone) return;
    try {
      await navigator.clipboard.writeText(phone);
      this.phoneCopyLabel.set('✓ Copiado');
    } catch {
      this.phoneCopyLabel.set('No se pudo copiar');
    }
    clearTimeout(this.phoneCopyTimer);
    this.phoneCopyTimer = setTimeout(() => this.phoneCopyLabel.set('Copiar'), 1800);
  }

  async onReceiptSelected(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;

    this.submitError.set(null);
    this.compressingImage.set(true);
    try {
      const compressed = await this.kioskService.compressReceiptImage(file);
      const prev = this.receiptPreviewUrl();
      if (prev) URL.revokeObjectURL(prev);
      this.receiptFile.set(compressed);
      this.receiptPreviewUrl.set(URL.createObjectURL(compressed));
    } catch {
      this.submitError.set('No se pudo procesar la captura seleccionada. Intenta con otra imagen.');
    } finally {
      this.compressingImage.set(false);
    }
  }

  submitOrder(): void {
    if (this.submitting() || this.cartCount() === 0) return;
    const mode = this.paymentMode();
    const total = this.cartTotal();

    if (mode === 'DIGITAL' || mode === 'MIXED') {
      const channel = this.selectedChannelInfo();
      if (!channel) {
        this.submitError.set('No hay canales digitales configurados. Elige pago en efectivo.');
        return;
      }
      if (!this.payerName().trim()) {
        this.submitError.set('Ingresa el nombre de quien realizó el pago.');
        return;
      }
      if (!this.operationCode().trim()) {
        this.submitError.set('Ingresa el código de operación del comprobante.');
        return;
      }
      if (!this.receiptFile()) {
        this.submitError.set('Adjunta la captura del pago por Yape o Plin.');
        return;
      }
      if (mode === 'MIXED') {
        const dig = Number(this.digitalAmount() || 0);
        if (dig <= 0 || dig >= total) {
          this.submitError.set('En pago mixto el monto digital debe ser mayor a 0 y menor al total.');
          return;
        }
      }
    }

    const payload: PublicKioskOrderPayload = {
      items: this.cart().map((l) => ({
        productId: l.product.id,
        quantity: l.quantity,
        notes: l.notes.trim() || undefined,
      })),
      paymentMode: mode,
      digitalChannel:
        mode === 'CASH' ? undefined : this.selectedChannelInfo()?.channel ?? this.digitalChannel(),
      digitalAmount:
        mode === 'DIGITAL' ? total : mode === 'MIXED' ? Number(this.digitalAmount()) : 0,
      cashAmount: mode === 'CASH' ? total : mode === 'MIXED' ? this.mixedCashAmount() : 0,
      cashReceived:
        mode === 'DIGITAL' ? undefined : Number(this.cashReceived() ?? (mode === 'CASH' ? total : this.mixedCashAmount())),
      payerName: mode === 'CASH' ? undefined : this.payerName().trim(),
      operationCode: mode === 'CASH' ? undefined : this.operationCode().trim(),
      customerReference: this.customerReference().trim() || undefined,
    };

    this.submitting.set(true);
    this.submitError.set(null);

    this.kioskService
      .placeOrder(this.qrToken, payload, mode === 'CASH' ? null : this.receiptFile())
      .subscribe({
        next: (created) => {
          this.submitting.set(false);
          this.checkoutOpen.set(false);
          this.cart.set([]);
          this.operationCode.set('');
          this.receiptFile.set(null);
          const prev = this.receiptPreviewUrl();
          if (prev) URL.revokeObjectURL(prev);
          this.receiptPreviewUrl.set(null);
          this.orders.update((list) => [created, ...list]);
          this.activeTab.set('ORDERS');
          this.submitSuccess.set(
            mode === 'DIGITAL'
              ? `Orden #${created.orderId} enviada. Estamos verificando tu comprobante.`
              : `Orden #${created.orderId} enviada. Un mozo se acercará a tu mesa para cobrar.`
          );
          this.refreshOrdersAndSession();
        },
        error: (err) => {
          this.submitting.set(false);
          this.submitError.set(err?.error?.message ?? 'No se pudo enviar tu pedido. Intenta nuevamente.');
        },
      });
  }

  orderStatusLabel(order: PublicKioskOrder): string {
    if (order.paymentStatus === 'REJECTED' || order.orderStatus === 'ANULADO') {
      return 'Rechazado / Anulado';
    }
    if (order.paymentStatus === 'PENDING_DIGITAL_VERIFY') {
      return 'Verificando pago digital';
    }
    if (order.paymentStatus === 'PENDING_WAITER_CASH') {
      return 'Mozo en camino a cobrar';
    }
    const allDelivered = order.items.every((i) => i.preparationStatus === 'ENTREGADO');
    if (allDelivered) return 'Entregado en mesa';
    const anyReady = order.items.some((i) => i.preparationStatus === 'LISTO');
    if (anyReady) return '¡Listo! En camino a tu mesa';
    const anyPreparing = order.items.some((i) => i.preparationStatus === 'EN_PREPARACION');
    if (anyPreparing) return 'Preparándose en barra/cocina';
    return 'En cola de preparación';
  }
}
