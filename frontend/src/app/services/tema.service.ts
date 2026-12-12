import { effect, Injectable, signal } from '@angular/core';

export type Tema = 'claro' | 'oscuro';

const CLAVE = 'tema';
const COLOR_BARRA: Record<Tema, string> = { claro: '#E0482D', oscuro: '#121110' };

/**
 * Modo claro / oscuro de TAITA DISCO.
 * Primera visita: respeta la preferencia del sistema operativo. Si el usuario elige un tema,
 * se recuerda en este navegador (localStorage). El tema se aplica con <html data-theme="dark">
 * y los colores salen de los tokens CSS de styles.css.
 */
@Injectable({ providedIn: 'root' })
export class TemaService {
  private readonly consulta = window.matchMedia?.('(prefers-color-scheme: dark)');

  tema = signal<Tema>(this.leerGuardado() ?? (this.consulta?.matches ? 'oscuro' : 'claro'));

  constructor() {
    effect(() => this.aplicar(this.tema()));

    // Si el usuario nunca eligió, sigue los cambios del sistema (p. ej. modo noche automático)
    this.consulta?.addEventListener?.('change', (e) => {
      if (!this.leerGuardado()) this.tema.set(e.matches ? 'oscuro' : 'claro');
    });
  }

  esOscuro(): boolean {
    return this.tema() === 'oscuro';
  }

  alternar(): void {
    const nuevo: Tema = this.esOscuro() ? 'claro' : 'oscuro';
    try {
      localStorage.setItem(CLAVE, nuevo);
    } catch {
      /* navegación privada: el tema igual cambia, solo no se recuerda */
    }
    // Transición suave solo durante el cambio manual
    const html = document.documentElement;
    html.classList.add('cambiando-tema');
    this.tema.set(nuevo);
    setTimeout(() => html.classList.remove('cambiando-tema'), 300);
  }

  private aplicar(tema: Tema): void {
    const html = document.documentElement;
    html.dataset['theme'] = tema === 'oscuro' ? 'dark' : 'light';
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', COLOR_BARRA[tema]);
  }

  private leerGuardado(): Tema | null {
    try {
      const v = localStorage.getItem(CLAVE);
      return v === 'claro' || v === 'oscuro' ? v : null;
    } catch {
      return null;
    }
  }
}
