import { Component, Input, OnDestroy, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { mensajeDeError } from '../../core/mensajes';
import { FondoAccesoComponent } from '../../shared/fondo-acceso.component';

const ESPERA_REENVIO_S = 60;

/**
 * Verificación de la cuenta: la persona escribe el código de 6 dígitos que llegó a su correo al registrarse.
 * Vence a los 10 minutos y admite 5 intentos; puede pedir otro código (con una espera de 1 minuto entre pedidos).
 */
@Component({
  selector: 'app-verificar-cuenta',
  standalone: true,
  imports: [ReactiveFormsModule, RouterLink, FondoAccesoComponent],
  template: `
    <app-fondo-acceso>
      <h1>Verifique su correo</h1>
      @if (!verificada()) {
        <p>
          Le enviamos un código de 6 dígitos para activar la cuenta <strong>{{ usuario }}</strong
          >. Escríbalo aquí. Vence en 10 minutos.
        </p>

        <form [formGroup]="form" (ngSubmit)="verificar()" novalidate>
          <div class="input-group login-input">
            <span class="input-group-text"><i class="fa fa-key" aria-hidden="true"></i></span>
            <label for="codigo" class="visually-hidden">Código de 6 dígitos</label>
            <input
              id="codigo"
              class="form-control codigo-entrada"
              placeholder="000000"
              formControlName="codigo"
              inputmode="numeric"
              autocomplete="one-time-code"
              maxlength="6"
              [attr.aria-invalid]="form.controls.codigo.invalid && form.controls.codigo.dirty"
            />
          </div>
          @if (form.controls.codigo.invalid && form.controls.codigo.dirty) {
            <small class="campo-error">El código tiene 6 dígitos.</small>
          }

          <button type="submit" class="btn btn-primary login-btn" [disabled]="form.invalid || cargando()">
            <i class="fa fa-check me-2" aria-hidden="true"></i>{{ cargando() ? 'Verificando...' : 'Verificar cuenta' }}
          </button>
        </form>

        <div class="login-help mt-3">
          @if (espera() > 0) {
            Podrá pedir otro código en {{ espera() }} s.
          } @else {
            ¿No le llegó? <button type="button" class="enlace-boton" (click)="reenviar()" [disabled]="reenviando()">Enviar otro código</button>
          }
          <br />Revise también la carpeta de correo no deseado.
        </div>
      } @else {
        <div class="alert alert-success" role="status">
          <i class="fa fa-check-circle me-2" aria-hidden="true"></i>{{ mensaje() }}
        </div>
        <a class="btn btn-primary login-btn" routerLink="/login">Iniciar sesión</a>
      }

      @if (aviso() && !verificada()) {
        <div class="alert alert-info text-center mt-3" role="status">{{ aviso() }}</div>
      }
      @if (error()) {
        <div class="alert alert-danger text-center mt-3" role="alert">{{ error() }}</div>
      }

      <div class="login-help mt-3"><a routerLink="/login">Volver a iniciar sesión</a></div>
    </app-fondo-acceso>
  `,
  styles: [
    `
      .codigo-entrada {
        letter-spacing: 0.4em;
        text-align: center;
        font-size: 1.3rem;
        font-variant-numeric: tabular-nums;
      }
      .enlace-boton {
        border: 0;
        background: none;
        padding: 0;
        color: var(--bs-link-color);
        text-decoration: underline;
        cursor: pointer;
      }
      .enlace-boton:disabled {
        opacity: 0.6;
        cursor: default;
      }
    `,
  ],
})
export class VerificarCuentaComponent implements OnDestroy {
  /** Llega de /verificar-cuenta?usuario=... (withComponentInputBinding). */
  @Input() usuario = '';
  /** 1 cuando viene recién del registro: el código ya se envió. */
  @Input() nueva = '';

  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);

  readonly form = this.fb.nonNullable.group({ codigo: ['', [Validators.required, Validators.pattern(/^\d{6}$/)]] });
  readonly cargando = signal(false);
  readonly reenviando = signal(false);
  readonly verificada = signal(false);
  readonly mensaje = signal('');
  readonly error = signal('');
  readonly aviso = signal('');
  readonly espera = signal(ESPERA_REENVIO_S);
  private temporizador?: ReturnType<typeof setInterval>;

  constructor() {
    this.iniciarEspera();
  }

  ngOnDestroy(): void {
    clearInterval(this.temporizador);
  }

  verificar(): void {
    if (this.form.invalid) return;
    this.cargando.set(true);
    this.error.set('');
    this.auth.verificarCorreo(this.usuario, this.form.controls.codigo.value).subscribe({
      next: (r) => {
        this.mensaje.set(r.mensaje);
        this.verificada.set(true);
        this.cargando.set(false);
      },
      error: (e) => {
        this.error.set(mensajeDeError(e));
        this.cargando.set(false);
      },
    });
  }

  reenviar(): void {
    this.reenviando.set(true);
    this.error.set('');
    this.auth.reenviarCodigo(this.usuario).subscribe({
      next: (r) => {
        this.aviso.set(r.mensaje);
        this.reenviando.set(false);
        this.iniciarEspera();
      },
      error: (e) => {
        this.error.set(mensajeDeError(e));
        this.reenviando.set(false);
      },
    });
  }

  private iniciarEspera(): void {
    clearInterval(this.temporizador);
    this.espera.set(ESPERA_REENVIO_S);
    this.temporizador = setInterval(() => {
      this.espera.update((s) => Math.max(0, s - 1));
      if (this.espera() === 0) clearInterval(this.temporizador);
    }, 1000);
  }
}
