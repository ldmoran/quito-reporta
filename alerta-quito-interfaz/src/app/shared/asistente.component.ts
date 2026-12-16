import { Component, ElementRef, HostListener, ViewChild, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AsistenteService, RespuestaAsistente } from '../core/asistente.service';

interface Mensaje {
  de: 'persona' | 'asistente';
  texto: string;
  emergencia?: boolean;
}

const MAX = 500;
const SIN_SERVICIO =
  'El asistente no está disponible en este momento. Si es una emergencia, llama al 911.';

/**
 * Asistente de ayuda: botón flotante que abre un chat con el microservicio en Python. No guarda nada: la conversación
 * vive solo en esta pantalla. Si el servicio no responde, la ayuda de la propia aplicación sigue funcionando.
 */
@Component({
  selector: 'app-asistente',
  standalone: true,
  imports: [FormsModule],
  template: `
    <button
      type="button"
      class="asistente-boton"
      [attr.aria-expanded]="abierto()"
      aria-controls="panel-asistente"
      (click)="alternar()"
    >
      <i [class]="abierto() ? 'fa fa-times' : 'fa fa-question-circle'" aria-hidden="true"></i>
      <span>{{ abierto() ? 'Cerrar ayuda' : 'Ayuda' }}</span>
    </button>

    @if (abierto()) {
      <section id="panel-asistente" class="asistente-panel" role="dialog" aria-label="Asistente de ayuda">
        <header>
          <strong>Asistente de Alerta Quito</strong>
          <small>Respuestas automáticas; no guarda lo que escribes.</small>
        </header>

        <div class="asistente-mensajes" role="log" aria-live="polite" #lista>
          @for (m of mensajes(); track $index) {
            <div class="burbuja" [class.persona]="m.de === 'persona'" [class.emergencia]="m.emergencia">
              @for (linea of lineas(m.texto); track $index) {
                <p>{{ linea }}</p>
              }
              @if (m.emergencia) {
                <a class="btn btn-danger btn-sm" href="tel:911"><i class="fa fa-phone me-1" aria-hidden="true"></i>Llamar al 911</a>
              }
            </div>
          }
          @if (pensando()) {
            <div class="burbuja"><em>Escribiendo...</em></div>
          }
        </div>

        @if (sugerencias().length > 0) {
          <div class="asistente-sugerencias" role="group" aria-label="Preguntas sugeridas">
            @for (s of sugerencias(); track s) {
              <button type="button" class="sugerencia" (click)="enviar(s)" [disabled]="pensando()">{{ s }}</button>
            }
          </div>
        }

        <form class="asistente-formulario" (ngSubmit)="enviar(texto)" novalidate>
          <label for="asistente-texto" class="visually-hidden">Escribe tu pregunta</label>
          <input
            #entrada
            id="asistente-texto"
            name="texto"
            class="form-control"
            [(ngModel)]="texto"
            [maxLength]="max"
            placeholder="Escribe tu pregunta"
            autocomplete="off"
          />
          <button type="submit" class="btn btn-primary" [disabled]="pensando() || !texto.trim()" aria-label="Enviar pregunta">
            <i class="fa fa-paper-plane" aria-hidden="true"></i>
          </button>
        </form>
      </section>
    }
  `,
  styles: [
    `
      :host {
        position: fixed;
        right: 16px;
        bottom: 16px;
        z-index: 1200;
        display: flex;
        flex-direction: column;
        align-items: flex-end;
        gap: 10px;
      }
      .asistente-boton {
        display: inline-flex;
        align-items: center;
        gap: 8px;
        min-height: 48px;
        padding: 0 18px;
        border: 0;
        border-radius: 999px;
        background: #004080;
        color: #ffffff;
        font-weight: 700;
        box-shadow: 0 6px 18px rgba(15, 23, 42, 0.28);
        cursor: pointer;
      }
      .asistente-boton:hover {
        background: #00305f;
      }
      .asistente-panel {
        display: flex;
        flex-direction: column;
        width: min(380px, calc(100vw - 32px));
        max-height: min(560px, calc(100vh - 110px));
        border: 1px solid #d5dde6;
        border-radius: 16px;
        background: #ffffff;
        box-shadow: 0 12px 34px rgba(15, 23, 42, 0.28);
        overflow: hidden;
      }
      header {
        display: flex;
        flex-direction: column;
        padding: 12px 14px;
        background: #f3f8fc;
        border-bottom: 1px solid #e3e9ef;
      }
      header small {
        color: #5b6773;
      }
      .asistente-mensajes {
        flex: 1;
        overflow-y: auto;
        padding: 12px 14px;
        display: flex;
        flex-direction: column;
        gap: 8px;
      }
      .burbuja {
        align-self: flex-start;
        max-width: 92%;
        padding: 8px 12px;
        border-radius: 12px;
        background: #eef3f8;
      }
      .burbuja p {
        margin: 0 0 6px;
      }
      .burbuja p:last-child {
        margin-bottom: 0;
      }
      .burbuja.persona {
        align-self: flex-end;
        background: #006699;
        color: #ffffff;
      }
      .burbuja.emergencia {
        background: #fff4f3;
        border: 1px solid #f1c4c0;
        color: #8e1b14;
      }
      .asistente-sugerencias {
        display: flex;
        flex-wrap: wrap;
        gap: 6px;
        padding: 0 14px 8px;
      }
      .sugerencia {
        min-height: 36px;
        padding: 4px 12px;
        border: 1px solid #cdd7e1;
        border-radius: 999px;
        background: #ffffff;
        color: #004a70;
        font-size: 0.85rem;
        text-align: left;
        cursor: pointer;
      }
      .sugerencia:hover:not(:disabled) {
        border-color: #006699;
        background: #f3f8fc;
      }
      .asistente-formulario {
        display: flex;
        gap: 8px;
        padding: 10px 14px 12px;
        border-top: 1px solid #e3e9ef;
      }
    `,
  ],
})
export class AsistenteComponent {
  private readonly api = inject(AsistenteService);

  readonly max = MAX;
  readonly abierto = signal(false);
  readonly pensando = signal(false);
  readonly mensajes = signal<Mensaje[]>([]);
  readonly sugerencias = signal<string[]>([]);
  texto = '';
  private iniciado = false;

  @ViewChild('entrada') private entrada?: ElementRef<HTMLInputElement>;
  @ViewChild('lista') private lista?: ElementRef<HTMLElement>;

  alternar(): void {
    this.abierto.update((a) => !a);
    if (!this.abierto()) return;
    if (!this.iniciado) this.saludar();
    setTimeout(() => this.entrada?.nativeElement.focus());
  }

  @HostListener('document:keydown.escape')
  cerrarConEscape(): void {
    if (this.abierto()) this.abierto.set(false);
  }

  lineas(texto: string): string[] {
    return texto.split('\n').filter((l) => l.trim() !== '');
  }

  enviar(mensaje: string): void {
    const limpio = mensaje.trim();
    if (!limpio || this.pensando()) return;
    this.texto = '';
    this.agregar({ de: 'persona', texto: limpio });
    this.pensando.set(true);
    this.api.preguntar(limpio).subscribe({
      next: (r) => this.recibir(r),
      error: () => {
        this.pensando.set(false);
        this.agregar({ de: 'asistente', texto: SIN_SERVICIO, emergencia: true });
      },
    });
  }

  private saludar(): void {
    this.iniciado = true;
    this.api.inicio().subscribe({
      next: (r) => this.recibir(r),
      error: () => {
        this.iniciado = false;
        this.agregar({ de: 'asistente', texto: SIN_SERVICIO, emergencia: true });
      },
    });
  }

  private recibir(r: RespuestaAsistente): void {
    this.pensando.set(false);
    this.agregar({ de: 'asistente', texto: r.respuesta, emergencia: r.emergencia });
    this.sugerencias.set(r.sugerencias);
  }

  private agregar(m: Mensaje): void {
    this.mensajes.update((l) => [...l, m]);
    setTimeout(() => {
      const el = this.lista?.nativeElement;
      if (el) el.scrollTop = el.scrollHeight;
    });
  }
}
