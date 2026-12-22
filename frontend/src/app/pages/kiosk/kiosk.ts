import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import {
  KioskCategoryItem,
  KioskProductItem,
  PublicKioskMenu,
  PublicKioskOrder,
  PublicKioskOrderPayload,
} from '../../models/kiosk.model';
import { KioskService } from '../../services/kiosk.service';
import { downloadSessionAccountPdf } from './kiosk-ticket-pdf';

interface CartLine {
  product: KioskProductItem;
  quantity: number;
  notes: string;
}

export interface MenuSection {
  category: KioskCategoryItem | null;
  title: string;
  items: KioskProductItem[];
}

@Component({
  selector: 'app-kiosk',
  imports: [CommonModule, FormsModule],
  templateUrl: './kiosk.html',
  styleUrl: './kiosk.css',
})
export class Kiosk implements OnInit, OnDestroy {
  private route = inject(ActivatedRoute);
  private router = inject(Router);
  private kioskService = inject(KioskService);

  sessionToken = '';
  loading = signal<boolean>(true);
  loadError = signal<string | null>(null);
  sessionEnded = signal<boolean>(false);
  menu = signal<PublicKioskMenu | null>(null);
  orders = signal<PublicKioskOrder[]>([]);

  activeTab = signal<'MENU' | 'ORDERS'>('MENU');
  selectedCategoryId = signal<number | null>(null);
  searchTerm = signal<string>('');
  cart = signal<CartLine[]>([]);

  // Modal de personalización, confirmación y avisos
  editingNotesProductId = signal<number | null>(null);
  checkoutOpen = signal<boolean>(false);
  submitting = signal<boolean>(false);
  submitError = signal<string | null>(null);
  customerReference = signal<string>('');
  justSentOrder = signal<PublicKioskOrder | null>(null);
  waiterTransferNotice = signal<string | null>(null);

  readonly quickNotes = ['Sin hielo', 'Bien helada', 'Poco dulce', 'Sin limón'];
  private pollTimer?: ReturnType<typeof setTimeout>;
  private readonly onVisibilityChange = () => {
    if (!document.hidden && this.sessionToken && !this.sessionEnded()) {
      this.refreshOrdersAndSession();
      this.schedulePoll();
    }
  };

  // Agrupación editorial por categorías para mostrar la carta como menú impreso
  menuSections = computed<MenuSection[]>(() => {
    const m = this.menu();
    if (!m) return [];
    const catId = this.selectedCategoryId();
    const term = this.searchTerm().trim().toLowerCase();

    const filtered = m.products.filter((p) => {
      const matchCat = catId === null || p.categoryId === catId;
      const matchTerm = !term || p.name.toLowerCase().includes(term);
      return matchCat && matchTerm;
    });

    const sections: MenuSection[] = [];
    for (const cat of m.categories) {
      const items = filtered.filter((p) => p.categoryId === cat.id);
      if (items.length > 0) {
        sections.push({ category: cat, title: cat.name, items });
      }
    }
    const uncategorized = filtered.filter(
      (p) => p.categoryId === null || !m.categories.some((c) => c.id === p.categoryId)
    );
    if (uncategorized.length > 0) {
      sections.push({ category: null, title: 'Especiales de la Casa', items: uncategorized });
    }
    return sections;
  });

  // Órdenes pagadas en orden cronológico para el PDF acumulativo (Pedido 1, Pedido 2...)
  paidOrders = computed(() =>
    this.orders()
      .filter((o) => o.orderStatus === 'PAGADO' || o.paymentStatus === 'VERIFIED_AND_SETTLED')
      .sort((a, b) => new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime())
  );

  // Todas las órdenes en orden cronológico para numerar rondas en Mis Pedidos
  chronologicalOrders = computed(() =>
    [...this.orders()].sort(
      (a, b) => new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime()
    )
  );

  cartCount = computed(() => this.cart().reduce((acc, l) => acc + l.quantity, 0));
  cartTotal = computed(() =>
    this.cart().reduce((acc, l) => acc + Number(l.product.price) * l.quantity, 0)
  );

  ngOnInit(): void {
    this.route.paramMap.subscribe((params) => {
      const sToken = params.get('sessionToken');
      const tableQr = params.get('tableQrToken') ?? params.get('qrToken');

      if (sToken) {
        this.sessionToken = sToken;
        this.loadKioskData();
        document.addEventListener('visibilitychange', this.onVisibilityChange);
        this.schedulePoll();
      } else if (tableQr) {
        this.resolveTableEntry(tableQr);
      } else {
        this.loading.set(false);
        this.loadError.set('Enlace de mesa no válido.');
      }
    });
  }

  ngOnDestroy(): void {
    document.removeEventListener('visibilitychange', this.onVisibilityChange);
    if (this.pollTimer) clearTimeout(this.pollTimer);
  }

  private schedulePoll(): void {
    if (this.pollTimer) clearTimeout(this.pollTimer);
    if (!this.sessionToken || this.sessionEnded()) return;
    const hasActive = this.orders().some((o) =>
      o.paymentStatus !== 'REJECTED' && o.items?.some((it) => it.preparationStatus !== 'ENTREGADO')
    );
    const delayMs = hasActive ? 8000 : 20000;
    this.pollTimer = setTimeout(() => {
      if (!document.hidden) this.refreshOrdersAndSession();
      this.schedulePoll();
    }, delayMs);
  }

  private resolveTableEntry(tableQrToken: string): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.kioskService.enterTable(tableQrToken).subscribe({
      next: (entry) => {
        this.router.navigate(['/kiosk/s', entry.sessionToken], { replaceUrl: true });
      },
      error: (err) => {
        this.loading.set(false);
        this.loadError.set(err?.error?.message ?? 'No se pudo iniciar la sesión en esta mesa.');
      },
    });
  }

  loadKioskData(): void {
    if (!this.sessionToken) return;
    this.loading.set(true);
    this.loadError.set(null);
    this.sessionEnded.set(false);
    this.kioskService.loadMenuBySession(this.sessionToken).subscribe({
      next: (data) => {
        this.menu.set(data);
        this.loading.set(false);
        this.refreshOrders();
      },
      error: (err) => {
        this.loading.set(false);
        if (err?.status === 410) {
          this.sessionEnded.set(true);
          if (this.pollTimer) clearInterval(this.pollTimer);
        } else {
          this.loadError.set(err?.error?.message ?? 'No se pudo cargar la carta para esta mesa.');
        }
      },
    });
  }

  private refreshOrdersAndSession(): void {
    if (!this.sessionToken || this.loading() || this.sessionEnded()) return;
    const prevWaiter = this.menu()?.assignedWaiterName ?? null;
    this.kioskService.loadMenuBySession(this.sessionToken).subscribe({
      next: (data) => {
        this.menu.set(data);
        const nextWaiter = data.assignedWaiterName ?? null;
        if (nextWaiter && prevWaiter && nextWaiter !== prevWaiter) {
          this.waiterTransferNotice.set(`Ahora te atiende ${nextWaiter}`);
          setTimeout(() => this.waiterTransferNotice.set(null), 6000);
        }
      },
      error: (err) => {
        if (err?.status === 410) {
          this.sessionEnded.set(true);
          if (this.pollTimer) clearInterval(this.pollTimer);
        }
      },
    });
    this.refreshOrders();
  }

  refreshOrders(): void {
    if (!this.sessionToken || this.sessionEnded()) return;
    this.kioskService.listOrdersBySession(this.sessionToken).subscribe({
      next: (list) => this.orders.set(list),
      error: (err) => {
        if (err?.status === 410) {
          this.sessionEnded.set(true);
          if (this.pollTimer) clearInterval(this.pollTimer);
        }
      },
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

  decrementFromCart(productId: number): void {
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

  toggleNotesEditor(productId: number): void {
    this.editingNotesProductId.set(
      this.editingNotesProductId() === productId ? null : productId
    );
  }

  setItemNotes(productId: number, notes: string): void {
    this.cart.set(
      this.cart().map((l) => (l.product.id === productId ? { ...l, notes } : l))
    );
  }

  appendQuickNote(productId: number, note: string): void {
    const current = this.notesInCart(productId).trim();
    if (current.toLowerCase().includes(note.toLowerCase())) return;
    const next = current ? `${current}, ${note}` : note;
    this.setItemNotes(productId, next.slice(0, 150));
  }

  openCheckout(): void {
    if (this.cartCount() === 0) return;
    this.submitError.set(null);
    this.checkoutOpen.set(true);
  }

  submitOrder(): void {
    if (this.submitting() || this.cartCount() === 0 || !this.sessionToken) return;
    const total = this.cartTotal();

    const payload: PublicKioskOrderPayload = {
      items: this.cart().map((l) => ({
        productId: l.product.id,
        quantity: l.quantity,
        notes: l.notes.trim() || undefined,
      })),
      paymentMode: 'CASH',
      cashAmount: total,
      cashReceived: total,
      customerReference: this.customerReference().trim() || undefined,
    };

    this.submitting.set(true);
    this.submitError.set(null);

    this.kioskService.placeOrderBySession(this.sessionToken, payload).subscribe({
      next: (created) => {
        this.submitting.set(false);
        this.checkoutOpen.set(false);
        this.cart.set([]);
        this.justSentOrder.set(created);
        this.orders.update((list) => [created, ...list]);
        this.activeTab.set('ORDERS');
        this.refreshOrdersAndSession();
      },
      error: (err) => {
        this.submitting.set(false);
        if (err?.status === 410) {
          this.checkoutOpen.set(false);
          this.sessionEnded.set(true);
          return;
        }
        this.submitError.set(
          err?.error?.message ?? 'No pudimos enviar tu pedido. Intenta nuevamente.'
        );
      },
    });
  }

  downloadAccumulatedPdf(): void {
    const paid = this.paidOrders();
    if (!paid.length) return;
    const m = this.menu();
    downloadSessionAccountPdf(
      paid,
      m?.tableNumber ?? 'Mesa',
      m?.assignedWaiterName ?? null
    );
  }

  orderStatusLabel(o: PublicKioskOrder): string {
    if (o.paymentStatus === 'REJECTED' || o.orderStatus === 'ANULADO') {
      return 'Pedido cancelado';
    }
    if (o.orderStatus === 'PAGADO' || o.paymentStatus === 'VERIFIED_AND_SETTLED') {
      return 'Pagado · En preparación / servido';
    }
    if (o.paymentStatus === 'COLLECTED_BY_WAITER') return 'Cobrado · En preparación';
    return 'Enviado · En espera de atención';
  }

  isPaidOrder(o: PublicKioskOrder): boolean {
    return o.orderStatus === 'PAGADO' || o.paymentStatus === 'VERIFIED_AND_SETTLED';
  }

  itemPrepLabel(status: string): string {
    switch (status) {
      case 'HOLD':
        return 'Por confirmar';
      case 'PENDIENTE':
        return 'En barra';
      case 'EN_PREPARACION':
        return 'Preparando';
      case 'LISTO':
        return 'Listo';
      case 'ENTREGADO':
        return 'Entregado';
      case 'ANULADO':
        return 'Anulado';
      default:
        return status;
    }
  }
}
