import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { ApiService } from '../../core/api.service';
import { etiquetaEstado } from '../../core/etiquetas';
import { mensajeDeError } from '../../core/mensajes';
import { Estadisticas } from '../../core/modelos';

@Component({
  selector: 'app-estadisticas',
  standalone: true,
  template: `
    <div class="dashboard-section">
      <div class="section-heading">
        <div>
          <h1>Estadísticas</h1>
          <p>Resumen de los reportes recibidos.</p>
        </div>
      </div>

      @if (error()) {
        <div class="alert alert-danger" role="alert">{{ error() }}</div>
      }
      @if (datos(); as s) {
        <dl class="resumen-envio resumen-estadisticas">
          <dt>Total de reportes</dt>
          <dd>{{ s.total }}</dd>
          <dt>Sin respuesta</dt>
          <dd [class.texto-alerta]="s.sinRespuesta > 0">
            {{ s.sinRespuesta }}
            <small class="text-muted">
              reportes que nadie ha tomado pasado el plazo (30 min en emergencias, 48 h en el resto)
            </small>
          </dd>
        </dl>
        <h2 class="subtitulo-barras">Por estado</h2>
        @for (fila of porEstado(); track fila.nombre) {
          <div class="fila-barra">
            <span>{{ fila.nombre }}</span>
            <div><i [style.width.%]="fila.porcentaje"></i></div>
            <strong>{{ fila.valor }}</strong>
          </div>
        } @empty {
          <p class="text-muted">Aún no hay reportes.</p>
        }
        <h2 class="subtitulo-barras mt-4">Por tipo de incidente</h2>
        @for (fila of porTipo(); track fila.nombre) {
          <div class="fila-barra">
            <span>{{ fila.nombre }}</span>
            <div><i [style.width.%]="fila.porcentaje"></i></div>
            <strong>{{ fila.valor }}</strong>
          </div>
        }
      } @else if (!error()) {
        <p class="text-muted">Cargando...</p>
      }
    </div>
  `,
})
export class EstadisticasComponent implements OnInit {
  private readonly api = inject(ApiService);

  readonly datos = signal<Estadisticas | null>(null);
  readonly error = signal('');

  readonly porEstado = computed(() => this.filas(this.datos()?.porEstado ?? {}, etiquetaEstado));
  readonly porTipo = computed(() => this.filas(this.datos()?.porTipo ?? {}, (n) => n));

  ngOnInit(): void {
    this.api.estadisticas().subscribe({
      next: (s) => this.datos.set(s),
      error: (e) => this.error.set(mensajeDeError(e)),
    });
  }

  private filas(datos: Record<string, number>, etiqueta: (n: string) => string) {
    const maximo = Math.max(1, ...Object.values(datos));
    return Object.entries(datos).map(([nombre, valor]) => ({
      nombre: etiqueta(nombre),
      valor,
      porcentaje: (valor / maximo) * 100,
    }));
  }
}
