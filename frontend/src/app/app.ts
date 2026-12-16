import { Component, computed, effect, HostListener, inject, OnDestroy, OnInit, signal, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { HttpClient } from '@angular/common/http';
import { AuthService } from './services/auth.service';
import { NotificacionService } from './services/notificacion.service';
import { TemaService } from './services/tema.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App implements OnInit, OnDestroy {
  protected auth = inject(AuthService);
  protected notif = inject(NotificacionService);
  protected tema = inject(TemaService);
  private router = inject(Router);
  private http = inject(HttpClient);

  // Contador ligero de tragos LISTOS para recoger (solo mozos)
  listosParaRecoger = signal<number>(0);
  private listosTimer?: ReturnType<typeof setInterval>;

  // URL actual: en rutas públicas (/login, /kiosk, /reservar) se oculta la barra del personal
  private urlActual = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects)
    ),
    { initialValue: this.router.url }
  );
  esLogin = computed(() => {
    const url = this.urlActual() ?? '';
    return url.startsWith('/login') || url.startsWith('/kiosk') || url.startsWith('/reservar') || url.startsWith('/evento');
  });

  // Menú lateral como cajón en celular: se cierra al navegar y bloquea el scroll de fondo mientras está abierto
  menuAbierto = signal<boolean>(false);

  constructor() {
    effect(() => {
      this.urlActual();
      untracked(() => this.menuAbierto.set(false));
    });
    effect(() => document.body.classList.toggle('menu-abierto', this.menuAbierto()));
  }

  @HostListener('document:keydown.escape')
  cerrarMenu(): void {
    this.menuAbierto.set(false);
  }

  // Reloj digital en vivo para el personal del bar
  horaActual = signal<string>(this.obtenerHora());
  private relojTimer?: ReturnType<typeof setInterval>;

  ngOnInit(): void {
    this.relojTimer = setInterval(() => {
      this.horaActual.set(this.obtenerHora());
    }, 1000);
    this.actualizarListos();
    this.listosTimer = setInterval(() => this.actualizarListos(), 10000);
  }

  private actualizarListos(): void {
    if (!this.auth.logueado() || !this.auth.esMesero() || this.esLogin()) {
      this.listosParaRecoger.set(0);
      return;
    }
    this.http.get<Array<{ estadoPreparacion?: string }>>('/api/v1/pedidos/servicio/cola').subscribe({
      next: (items) => {
        const count = (items ?? []).filter((i) => i.estadoPreparacion === 'LISTO').length;
        this.listosParaRecoger.set(count);
      },
      error: () => {},
    });
  }

  ngOnDestroy(): void {
    if (this.relojTimer) {
      clearInterval(this.relojTimer);
    }
    if (this.listosTimer) {
      clearInterval(this.listosTimer);
    }
  }

  private obtenerHora(): string {
    const ahora = new Date();
    return ahora.toLocaleTimeString('es-PE', { hour12: false, hour: '2-digit', minute: '2-digit', second: '2-digit' });
  }

  obtenerRolNombre(rol: string | null | undefined): string {
    switch (rol) {
      case 'ROLE_ADMIN':
        return 'Administrador';
      case 'ROLE_MESERO':
        return 'Mesero';
      case 'ROLE_BARTENDER':
        return 'Bartender';
      case 'ROLE_CAJERO':
        return 'Cajero';
      case 'ROLE_HOST':
        return 'Puerta / Recepción';
      default:
        return 'Personal';
    }
  }

  obtenerRolIcono(rol: string | null | undefined): string {
    switch (rol) {
      case 'ROLE_ADMIN':
        return '🛡️';
      case 'ROLE_MESERO':
        return '👔';
      case 'ROLE_BARTENDER':
        return '🍸';
      case 'ROLE_HOST':
        return '🚪';
      case 'ROLE_CAJERO':
        return '💳';
      default:
        return '👤';
    }
  }

  // Cierra sesión y regresa al login
  salir(): void {
    this.auth.logout();
    this.notif.limpiar();
    this.router.navigate(['/login']);
  }
}
