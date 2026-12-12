import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink, RouterLinkActive } from '@angular/router';
import { PanelLateral } from '../../components/panel-lateral/panel-lateral';
import { map } from 'rxjs/operators';
import { extraerErrorApi } from '../../models/api-error';
import { Anulacion } from '../../models/anulacion.model';
import { HistorialAcceso } from '../../models/historial-acceso.model';
import { Rol } from '../../models/rol.model';
import { Usuario, UsuarioDTO } from '../../models/usuario.model';
import { AuditoriaService } from '../../services/auditoria.service';
import { AuthService } from '../../services/auth.service';
import { NotificacionService } from '../../services/notificacion.service';
import { RolService } from '../../services/rol.service';
import { UsuarioService } from '../../services/usuario.service';

export const SECCIONES_USUARIOS = ['personal', 'auditoria', 'anulaciones'] as const;
export type SeccionUsuarios = (typeof SECCIONES_USUARIOS)[number];

@Component({
  selector: 'app-usuarios',
  imports: [CommonModule, FormsModule, RouterLink, RouterLinkActive, PanelLateral],
  templateUrl: './usuarios.html',
  styleUrl: './usuarios.css',
})
export class Usuarios implements OnInit {
  private usuarioService = inject(UsuarioService);
  private rolService = inject(RolService);
  private auditoriaService = inject(AuditoriaService);
  private auth = inject(AuthService);
  private notif = inject(NotificacionService);

  // Pestaña activa: 'personal' o 'auditoria'
  private route = inject(ActivatedRoute);

  // La pestaña activa la define la URL (/usuarios/<seccion>): sobrevive a recargas y al botón Atrás
  private seccion = toSignal(this.route.paramMap.pipe(map((p) => p.get('seccion'))), { initialValue: null });
  pestana = computed<SeccionUsuarios>(() => {
    const s = this.seccion();
    return SECCIONES_USUARIOS.includes(s as SeccionUsuarios) ? (s as SeccionUsuarios) : 'personal';
  });

  // Listados principales
  usuarios = signal<Usuario[]>([]);
  roles = signal<Rol[]>([]);
  accesos = signal<HistorialAcceso[]>([]);
  anulaciones = signal<Anulacion[]>([]);
  cargando = signal<boolean>(false);

  // Modal Crear Usuario
  modalCrear = signal<boolean>(false);
  guardando = signal<boolean>(false);
  nuevoUsuario = signal<UsuarioDTO>({
    nombreCompleto: '',
    username: '',
    password: '',
    pin: '',
    rol: 'ROLE_MESERO',
    activo: true,
  });

  // Modal Editar / Cambiar PIN
  usuarioEditando = signal<Usuario | null>(null);
  editNombre = signal<string>('');
  editRol = signal<string>('ROLE_MESERO');
  editPassword = signal<string>('');
  editPin = signal<string>('');

  // Cómputos
  filtroAuditoria = signal<string>('');
  accesosFiltrados = computed(() => {
    const q = this.filtroAuditoria().trim().toLowerCase();
    const ordenados = [...this.accesos()].sort((a, b) => b.id - a.id);
    if (!q) return ordenados;
    return ordenados.filter(
      (a) =>
        (a.usuario?.username ?? '').toLowerCase().includes(q) ||
        (a.ipTerminal ?? '').toLowerCase().includes(q) ||
        (a.metodoIngreso ?? '').toLowerCase().includes(q)
    );
  });
  totalPersonal = computed(() => this.usuarios().length);
  personalActivo = computed(() => this.usuarios().filter((u) => u.activo).length);

  ngOnInit(): void {
    this.cargarDatos();
  }

  cargarDatos(): void {
    this.cargando.set(true);
    this.usuarioService.listarTodos().subscribe((u) => this.usuarios.set(u));
    this.rolService.listarTodos().subscribe((r) => this.roles.set(r));
    this.auditoriaService.listarAnulaciones().subscribe({
      next: (a) => this.anulaciones.set(a),
      error: () => this.anulaciones.set([]),
    });
    this.auditoriaService.listarTodos().subscribe({
      next: (a) => {
        this.accesos.set(a);
        this.cargando.set(false);
      },
      error: () => this.cargando.set(false),
    });
  }

  // Activar o desactivar empleado
  toggleEstado(u: Usuario): void {
    if (u.username === this.auth.sesion()?.username && u.activo) {
      this.notif.mostrar('No puedes bloquear tu propia cuenta mientras estás conectado.');
      return;
    }
    if (this.guardando()) return;
    this.guardando.set(true);
    const nuevoEstado = !u.activo;
    this.usuarioService.cambiarEstado(u.id, nuevoEstado).subscribe({
      next: () => {
        this.guardando.set(false);
        this.usuarios.update((list) =>
          list.map((item) => (item.id === u.id ? { ...item, activo: nuevoEstado } : item))
        );
        const accion = nuevoEstado ? 'reactivado' : 'bloqueado';
        this.notif.mostrar(`Empleado ${u.nombreCompleto} ${accion}.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'Error al cambiar estado.');
      },
    });
  }

  // Guardar nuevo empleado
  guardarUsuario(): void {
    if (this.guardando()) return;
    const raw = this.nuevoUsuario();
    if (!raw.nombreCompleto.trim() || !raw.username.trim() || !raw.password) {
      this.notif.mostrar('Completa el nombre, usuario y contraseña.');
      return;
    }
    // Mismo mínimo que exige el backend al crear
    if (raw.password.length < 6) {
      this.notif.mostrar('La contraseña debe tener al menos 6 caracteres.');
      return;
    }
    const pinLimpio = (raw.pin ?? '').trim();
    if (pinLimpio && !/^[0-9]{4}$/.test(pinLimpio)) {
      this.notif.mostrar('El PIN táctil debe tener exactamente 4 dígitos numéricos.');
      return;
    }
    const dto: UsuarioDTO = {
      nombreCompleto: raw.nombreCompleto.trim(),
      username: raw.username.trim(),
      password: raw.password,
      pin: pinLimpio || undefined,
      rol: raw.rol,
      activo: raw.activo ?? true,
    };

    this.guardando.set(true);
    this.usuarioService.crear(dto).subscribe({
      next: (creado) => {
        this.usuarios.update((list) => [...list, creado]);
        this.modalCrear.set(false);
        this.guardando.set(false);
        this.nuevoUsuario.set({
          nombreCompleto: '',
          username: '',
          password: '',
          pin: '',
          rol: 'ROLE_MESERO',
          activo: true,
        });
        this.notif.mostrar(`Empleado ${creado.nombreCompleto} registrado con éxito.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'Error al crear usuario.');
      },
    });
  }

  // Abrir modal de edición
  roleLabel(role: string): string {
    if (role === 'ROLE_HOST') return 'Puerta / Recepción';
    const name = role.replace(/^ROLE_/, '');
    return name.charAt(0) + name.slice(1).toLowerCase();
  }

  abrirModalEditar(u: Usuario): void {
    this.usuarioEditando.set(u);
    this.editNombre.set(u.nombreCompleto);
    this.editRol.set(u.rol);
    this.editPassword.set('');
    this.editPin.set('');
  }

  // Confirmar edición
  confirmarEdicion(): void {
    const u = this.usuarioEditando();
    if (!u || this.guardando()) return;

    const nombre = this.editNombre().trim();
    if (!nombre) {
      this.notif.mostrar('El nombre y apellidos no pueden quedar vacíos.');
      return;
    }

    const dto: UsuarioDTO = {
      nombreCompleto: nombre,
      username: u.username,
      rol: this.editRol(),
      activo: u.activo,
    };

    // Contraseña y PIN en blanco: el backend conserva los actuales
    const passNueva = this.editPassword();
    if (passNueva.trim()) {
      if (passNueva.length < 6) {
        this.notif.mostrar('La nueva contraseña debe tener al menos 6 caracteres.');
        return;
      }
      dto.password = passNueva;
    }

    const pinLimpio = this.editPin().trim();
    if (pinLimpio) {
      if (!/^[0-9]{4}$/.test(pinLimpio)) {
        this.notif.mostrar('El nuevo PIN debe tener exactamente 4 dígitos numéricos.');
        return;
      }
      dto.pin = pinLimpio;
    }

    this.guardando.set(true);
    this.usuarioService.actualizar(u.id, dto).subscribe({
      next: (actualizado) => {
        this.guardando.set(false);
        this.usuarios.update((list) =>
          list.map((item) => (item.id === actualizado.id ? actualizado : item))
        );
        this.usuarioEditando.set(null);
        this.notif.mostrar(`Datos y credenciales de ${actualizado.nombreCompleto} actualizados.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'Error al actualizar usuario.');
      },
    });
  }

  private mostrarError(e: any, fallback: string): void {
    const msg = extraerErrorApi(e, fallback);
    if (msg) this.notif.mostrar(msg);
  }
}
