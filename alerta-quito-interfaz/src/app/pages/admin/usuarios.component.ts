import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { AlertasService } from '../../core/alertas.service';
import { mensajeDeError } from '../../core/mensajes';
import { UsuarioAdmin } from '../../core/modelos';

const PERFIL: Record<string, string> = { CIUDAD: 'Ciudadano', FUNCIO: 'Funcionario', ADMINI: 'Administrador' };

@Component({
  selector: 'app-usuarios',
  standalone: true,
  imports: [FormsModule],
  template: `
    <div class="dashboard-section">
      <div class="section-heading">
        <div>
          <h1>Usuarios</h1>
          <p>Busque una cuenta para desbloquearla o restablecer su contraseña (ciudadanos, funcionarios y administradores).</p>
        </div>
      </div>

      <p class="text-muted">
        Un usuario se bloquea tras 3 intentos fallidos de ingreso. Quien olvida su contraseña puede recuperarla solo desde el
        login con el enlace que llega a su correo; esta opción es para cuando no puede hacerlo.
      </p>

      <div class="row g-2 mb-3 align-items-end">
        <div class="col-md-6">
          <label class="form-label" for="u-busqueda">Buscar</label>
          <input
            id="u-busqueda"
            class="form-control"
            type="search"
            placeholder="Usuario, nombre o correo"
            [ngModel]="busqueda()"
            (ngModelChange)="buscar($event)"
          />
        </div>
        <div class="col-auto text-muted small pb-2" role="status">
          {{ usuarios().length }} resultado(s){{ usuarios().length === 50 ? ' (se muestran los primeros 50; afine la búsqueda)' : '' }}
        </div>
      </div>

      @if (errorCarga()) {
        <div class="alert alert-danger" role="alert">{{ errorCarga() }}</div>
      }

      <div class="custom-table">
        <table class="table align-middle tabla-apilada">
          <thead>
            <tr>
              <th scope="col">Usuario</th>
              <th scope="col">Perfil</th>
              <th scope="col">Estado</th>
              <th scope="col"><span class="visually-hidden">Acciones</span></th>
            </tr>
          </thead>
          <tbody>
            @for (u of usuarios(); track u.usuario) {
              <tr [class.inactivo]="!u.activo">
                <td data-label="Usuario">
                  <span>
                    <strong>{{ u.usuario }}</strong><br />
                    <small class="text-muted">{{ u.nombreCompleto }} - {{ u.correo }}</small>
                  </span>
                </td>
                <td data-label="Perfil">{{ perfil(u) }}</td>
                <td data-label="Estado">
                  <span class="d-flex flex-wrap gap-1">
                    <span class="etiqueta" [class.estado-RESUELTO]="u.activo" [class.estado-RECHAZADO]="!u.activo">
                      {{ u.activo ? 'Activo' : 'Inactivo' }}
                    </span>
                    @if (u.bloqueado) {
                      <span class="etiqueta prioridad-1">Bloqueado</span>
                    }
                    @if (!u.correoVerificado) {
                      <span class="etiqueta alerta-espera">Correo sin verificar</span>
                    }
                  </span>
                </td>
                <td class="text-end acciones-fila">
                  <div class="acciones-envueltas">
                    @if (u.bloqueado) {
                      <button type="button" class="btn btn-secondary btn-sm" (click)="desbloquear(u)">
                        <i class="fa fa-unlock me-1" aria-hidden="true"></i>Desbloquear
                      </button>
                    }
                    <button type="button" class="btn btn-secondary btn-sm" (click)="restablecer(u)">
                      <i class="fa fa-refresh me-1" aria-hidden="true"></i>Restablecer clave
                    </button>
                  </div>
                </td>
              </tr>
            } @empty {
              <tr>
                <td colspan="4" class="text-center text-muted py-4">
                  {{ cargado() ? 'No hay usuarios que coincidan con la búsqueda.' : 'Cargando...' }}
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </div>
  `,
})
export class UsuariosComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly alertas = inject(AlertasService);

  readonly usuarios = signal<UsuarioAdmin[]>([]);
  readonly busqueda = signal('');
  readonly cargado = signal(false);
  readonly errorCarga = signal('');
  private espera?: ReturnType<typeof setTimeout>;

  ngOnInit(): void {
    this.cargar();
  }

  perfil(u: UsuarioAdmin): string {
    return u.perfiles.map((p) => PERFIL[p] ?? p).join(', ');
  }

  /** Espera un momento a que termine de escribir antes de consultar. */
  buscar(texto: string): void {
    this.busqueda.set(texto);
    clearTimeout(this.espera);
    this.espera = setTimeout(() => this.cargar(), 300);
  }

  private cargar(): void {
    this.api.usuariosAdmin(this.busqueda().trim()).subscribe({
      next: (lista) => {
        this.usuarios.set(lista);
        this.cargado.set(true);
        this.errorCarga.set('');
      },
      error: (e) => {
        this.errorCarga.set(mensajeDeError(e));
        this.cargado.set(true);
      },
    });
  }

  async desbloquear(u: UsuarioAdmin): Promise<void> {
    try {
      await firstValueFrom(this.api.desbloquearUsuario(u.usuario));
      this.alertas.exito(`${u.usuario} fue desbloqueado.`);
      this.cargar();
    } catch (e) {
      await this.alertas.error(mensajeDeError(e));
    }
  }

  async restablecer(u: UsuarioAdmin): Promise<void> {
    const ok = await this.alertas.confirmar({
      titulo: `¿Restablecer la clave de ${u.usuario}?`,
      texto: 'Se generará una contraseña temporal nueva y deberá cambiarla al ingresar.',
      boton: 'Sí, restablecer',
    });
    if (!ok) return;
    try {
      const r = await firstValueFrom(this.api.restablecerPassword(u.usuario));
      await this.alertas.credencial({ usuario: r.usuario, clave: r.passwordTemporal, correoEnviado: r.correoEnviado });
    } catch (e) {
      await this.alertas.error(mensajeDeError(e));
    }
  }
}
