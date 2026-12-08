import { Component, inject } from '@angular/core';
import { IsActiveMatchOptions, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from '../../../services/auth.service';

/**
 * Contenedor de Caja con rutas hijas: /caja (Cobrar), /caja/pedidos, /caja/mi-turno,
 * /caja/comprobantes, /caja/turnos y /caja/consolidated (Consolidado Multicaja, solo Administrador).
 * Solo dibuja la sub-navegación y el <router-outlet>; cada vista es un componente propio.
 */
@Component({
  selector: 'app-caja-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './caja-shell.html',
  styleUrl: './caja-shell.css',
})
export class CajaShell {
  protected auth = inject(AuthService);

  // "Cobrar" se marca solo en /caja exacto, aunque traiga ?mesaId=
  protected readonly soloCobrar: IsActiveMatchOptions = {
    paths: 'exact',
    queryParams: 'ignored',
    fragment: 'ignored',
    matrixParams: 'ignored',
  };
}
