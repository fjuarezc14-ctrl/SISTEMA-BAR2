import { inject } from '@angular/core';
import { Routes } from '@angular/router';
import { AuthService } from './services/auth.service';
import { adminGuard } from './guards/admin-guard';
import { authGuard } from './guards/auth-guard';
import { roleGuard } from './guards/role-guard';
import { seccionValida } from './guards/seccion-guard';
import { waiterCashGuard } from './guards/waiter-cash.guard';
import { Login } from './pages/login/login';
import { Mesas } from './pages/mesas/mesas';
import { Barra } from './pages/barra/barra';
import { CajaShell } from './pages/caja/caja-shell/caja-shell';
import { CajaComprobantes } from './pages/caja/comprobantes/caja-comprobantes';
import { CajaTurnos } from './pages/caja/turnos/caja-turnos';
import { SECCIONES_INVENTARIO } from './pages/inventario/inventory-sections';
import { SECCIONES_USUARIOS, Usuarios } from './pages/usuarios/usuarios';
import { NoEncontrado } from './pages/no-encontrado/no-encontrado';
import { SETTINGS_SECTIONS } from './pages/settings/settings-sections';

export const routes: Routes = [
  // Inicio inteligente: cada rol aterriza en su estación de trabajo; sin sesión, al login
  {
    path: '',
    pathMatch: 'full',
    redirectTo: () => {
      const auth = inject(AuthService);
      return auth.sesionVigente() ? auth.rutaInicialPorRol() : '/login';
    },
  },
  { path: 'login', component: Login },
  // Kiosco público de autopedido por QR en mesa (sin barra lateral ni autenticación)
  // El QR impreso apunta a /m/:tableQrToken y redirige a la sesión temporal /kiosk/s/:sessionToken
  { path: 'm/:tableQrToken', loadComponent: () => import('./pages/kiosk/kiosk').then((m) => m.Kiosk) },
  { path: 'kiosk/s/:sessionToken', loadComponent: () => import('./pages/kiosk/kiosk').then((m) => m.Kiosk) },
  { path: 'kiosk/:qrToken', loadComponent: () => import('./pages/kiosk/kiosk').then((m) => m.Kiosk) },
  // Reservas 100% web con lista de invitados y pase QR (sin WhatsApp ni login)
  { path: 'reservar', loadComponent: () => import('./pages/reserve/reserve').then((m) => m.Reserve) },
  { path: 'reserve', redirectTo: 'reservar', pathMatch: 'full' },
  { path: 'evento/:id', loadComponent: () => import('./pages/event-landing/event-landing').then((m) => m.EventLanding) },
  // Panel Ejecutivo financiero: exclusivo del Administrador
  {
    path: 'dashboard',
    canActivate: [authGuard, adminGuard],
    loadComponent: () => import('./pages/dashboard/dashboard').then((m) => m.Dashboard),
  },
  {
    path: 'reportes',
    canActivate: [authGuard, adminGuard],
    loadComponent: () => import('./pages/reports/reports').then((m) => m.Reports),
  },
  {
    path: 'servicio',
    canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_MESERO', 'ROLE_CAJERO'])],
    loadComponent: () => import('./pages/servicio/servicio').then(m => m.Servicio),
  },
  { path: 'mesas', component: Mesas, canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_MESERO', 'ROLE_CAJERO'])] },
  { path: 'comandas', redirectTo: 'caja/pedidos', pathMatch: 'full' },
  { path: 'mi-turno', redirectTo: 'caja/mi-turno', pathMatch: 'full' },
  { path: 'mozo/turno', redirectTo: 'caja/mi-turno', pathMatch: 'full' },
  { path: 'barra', component: Barra, canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_BARTENDER'])] },
  {
    path: 'puerta',
    loadComponent: () => import('./pages/door/door').then((m) => m.Door),
    canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_HOST', 'ROLE_CAJERO'])],
  },
  // Caja con sub-vistas: el guard del padre protege también a las rutas hijas
  {
    path: 'caja',
    component: CajaShell,
    canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_CAJERO', 'ROLE_MESERO'])],
    children: [
      {
        path: '',
        canActivate: [waiterCashGuard],
        loadComponent: () => import('./pages/caja/caja').then((m) => m.Caja),
      },
      {
        path: 'pedidos',
        canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_MESERO', 'ROLE_CAJERO'])],
        loadComponent: () => import('./pages/comandas/comandas').then((m) => m.Comandas),
      },
      {
        path: 'mi-turno',
        canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_MESERO']), waiterCashGuard],
        loadComponent: () => import('./pages/waiter-shift/waiter-shift').then((m) => m.WaiterShiftPage),
      },
      { path: 'comprobantes', canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_CAJERO'])], component: CajaComprobantes },
      { path: 'turnos', canActivate: [roleGuard(['ROLE_ADMIN', 'ROLE_CAJERO'])], component: CajaTurnos },
      // Consolidado Multicaja: solo Administrador (el cajero no ve montos de otras cajas)
      {
        path: 'consolidated',
        canActivate: [adminGuard],
        // Carga diferida: solo el Administrador descarga esta vista
        loadComponent: () => import('./pages/caja/consolidated/cash-consolidated').then((m) => m.CashConsolidated),
      },
    ],
  },
  // Pestañas con dirección propia: /inventario/stock, /inventario/compras... (recargar no pierde la pestaña)
  {
    path: 'inventario',
    canActivate: [authGuard, adminGuard],
    children: [
      {
        path: ':seccion',
        canMatch: [seccionValida(SECCIONES_INVENTARIO)],
        loadComponent: () => import('./pages/inventario/inventario').then((m) => m.Inventario),
      },
      { path: '**', redirectTo: 'stock' },
    ],
  },
  {
    path: 'usuarios',
    canActivate: [authGuard, adminGuard],
    children: [
      { path: ':seccion', component: Usuarios, canMatch: [seccionValida(SECCIONES_USUARIOS)] },
      { path: '**', redirectTo: 'personal' },
    ],
  },
  // Configuración del negocio (Administrador): /settings/cash-registers y /settings/payment-methods
  {
    path: 'settings',
    canActivate: [authGuard, adminGuard],
    children: [
      {
        path: ':section',
        canMatch: [seccionValida(SETTINGS_SECTIONS)],
        loadComponent: () => import('./pages/settings/settings').then((m) => m.Settings),
      },
      { path: '**', redirectTo: 'cash-registers' },
    ],
  },
  { path: '**', component: NoEncontrado },
];
