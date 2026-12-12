import { DatePipe } from '@angular/common';
import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Subscription, interval, startWith, switchMap } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { COLOR_PRIORIDAD, ETIQUETA_PRIORIDAD, etiquetaEstado, iconoTipo } from '../../core/etiquetas';
import { mensajeDeError } from '../../core/mensajes';
import { ReporteResumen } from '../../core/modelos';
import { EstadoChipComponent, PrioridadChipComponent } from '../../shared/insignias.component';
import { MapaComponent, PuntoMapa } from '../../shared/mapa.component';

const CADA_MS = 10_000;

type Filtro = 'todos' | 'emergencias' | 'sinrespuesta';

@Component({
  selector: 'app-bandeja',
  standalone: true,
  imports: [DatePipe, RouterLink, MapaComponent, EstadoChipComponent, PrioridadChipComponent],
  template: `
    <div class="dashboard-section">
      <div class="section-heading">
        <div>
          <h1>Bandeja de reportes</h1>
          <p>
            Reportes derivados a su entidad, con las emergencias primero.
            @if (actualizado()) {
              Actualizado a las {{ actualizado() | date: 'HH:mm:ss' }}; se renueva solo cada 10 segundos.
            }
          </p>
        </div>
        <div class="form-check">
          <input class="form-check-input" type="checkbox" id="cerrados" [checked]="incluirCerrados()" (change)="alternarCerrados($event)" />
          <label class="form-check-label" for="cerrados">Incluir cerrados</label>
        </div>
      </div>

      @if (nuevasEmergencias() > 0) {
        <div class="alert alert-danger py-2 d-flex align-items-center gap-2" role="alert">
          <span><i class="fa fa-bell me-2" aria-hidden="true"></i>Llegaron {{ nuevasEmergencias() }} reporte(s) de prioridad crítica.</span>
          <button type="button" class="btn btn-sm btn-light ms-auto" (click)="nuevasEmergencias.set(0)">Entendido</button>
        </div>
      }
      @if (error()) {
        <div class="alert alert-danger" role="alert">{{ error() }}</div>
      }

      @if (reportes().length > 0) {
        <div class="filtros-bandeja" role="group" aria-label="Filtrar reportes">
          <button type="button" class="filtro" [class.activo]="filtro() === 'todos'" [attr.aria-pressed]="filtro() === 'todos'" (click)="filtro.set('todos')">
            Todos <span class="cuenta">{{ reportes().length }}</span>
          </button>
          <button
            type="button"
            class="filtro"
            [class.activo]="filtro() === 'emergencias'"
            [attr.aria-pressed]="filtro() === 'emergencias'"
            (click)="filtro.set('emergencias')"
          >
            Emergencias <span class="cuenta">{{ totalEmergencias() }}</span>
          </button>
          <button
            type="button"
            class="filtro"
            [class.activo]="filtro() === 'sinrespuesta'"
            [attr.aria-pressed]="filtro() === 'sinrespuesta'"
            (click)="filtro.set('sinrespuesta')"
          >
            Sin respuesta <span class="cuenta" [class.alerta]="totalSinRespuesta() > 0">{{ totalSinRespuesta() }}</span>
          </button>
        </div>
      }

      @if (cargado() && reportes().length === 0) {
        <div class="estado-vacio">
          <i class="fa fa-inbox" aria-hidden="true"></i>
          <p class="mb-1"><strong>No hay reportes pendientes.</strong></p>
          <p class="text-muted mb-0">Cuando un ciudadano reporte un incidente de su entidad, aparecerá aquí.</p>
        </div>
      }

      @if (reportes().length > 0) {
        <app-mapa [puntos]="puntos()" (puntoClick)="abrir($event)" altura="260px" />
        <ul class="leyenda-mapa" aria-label="Colores del mapa por prioridad">
          @for (p of prioridades; track p) {
            <li><span class="punto" [style.background]="colores[p]"></span>{{ etiquetasPrioridad[p] }}</li>
          }
        </ul>

        @if (visibles().length === 0) {
          <p class="text-muted mt-3 mb-0">Ningún reporte coincide con este filtro.</p>
        }
        <ul class="lista-reportes">
          @for (r of visibles(); track r.id) {
            <li>
              <a class="reporte-item" [class.critico]="r.prioridad === 1" [routerLink]="['/reporte', r.id]">
                <span class="icono-tipo"><i [class]="icono(r.tipoIncidente)" aria-hidden="true"></i></span>
                <span class="cuerpo">
                  <strong>{{ r.tipoIncidente }}</strong>
                  <small>{{ r.codigo }} - {{ r.fechaCreacion | date: 'dd/MM/yyyy HH:mm' }} - {{ r.direccion || 'Sin dirección' }}</small>
                </span>
                @if (r.sinRespuesta) {
                  <span class="etiqueta alerta-espera" title="Nadie ha tomado este reporte">Sin respuesta · {{ r.horasEspera }} h</span>
                }
                <app-prioridad-chip [prioridad]="r.prioridad" />
                <app-estado-chip [estado]="r.estado" />
              </a>
            </li>
          }
        </ul>
      }
    </div>
  `,
})
export class BandejaComponent implements OnInit, OnDestroy {
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);

  readonly reportes = signal<ReporteResumen[]>([]);
  readonly incluirCerrados = signal(false);
  readonly cargado = signal(false);
  readonly error = signal('');
  readonly nuevasEmergencias = signal(0);
  readonly actualizado = signal<Date | null>(null);
  readonly filtro = signal<Filtro>('todos');
  readonly icono = iconoTipo;
  readonly prioridades = [1, 2, 3, 4];
  readonly colores = COLOR_PRIORIDAD;
  readonly etiquetasPrioridad = ETIQUETA_PRIORIDAD;

  readonly totalEmergencias = computed(() => this.reportes().filter((r) => r.esEmergencia).length);
  readonly totalSinRespuesta = computed(() => this.reportes().filter((r) => r.sinRespuesta).length);

  readonly visibles = computed(() => {
    const f = this.filtro();
    const todos = this.reportes();
    if (f === 'emergencias') return todos.filter((r) => r.esEmergencia);
    if (f === 'sinrespuesta') return todos.filter((r) => r.sinRespuesta);
    return todos;
  });

  readonly puntos = computed<PuntoMapa[]>(() =>
    this.visibles().map((r) => ({
      id: r.id,
      lat: r.latitud,
      lng: r.longitud,
      titulo: `${r.tipoIncidente} - ${etiquetaEstado(r.estado)}`,
      color: COLOR_PRIORIDAD[r.prioridad] ?? '#607d8b',
    })),
  );

  private suscripcion?: Subscription;
  private conocidos = new Set<number>();

  ngOnInit(): void {
    this.cargar();
  }

  ngOnDestroy(): void {
    this.suscripcion?.unsubscribe();
  }

  alternarCerrados(evento: Event): void {
    this.incluirCerrados.set((evento.target as HTMLInputElement).checked);
    this.cargar();
  }

  abrir(id: number): void {
    void this.router.navigate(['/reporte', id]);
  }

  private cargar(): void {
    this.suscripcion?.unsubscribe();
    this.suscripcion = interval(CADA_MS)
      .pipe(
        startWith(0),
        switchMap(() => this.api.bandeja(this.incluirCerrados())),
      )
      .subscribe({
        next: (lista) => {
          if (this.cargado()) {
            const nuevas = lista.filter((r) => r.prioridad === 1 && !this.conocidos.has(r.id)).length;
            if (nuevas > 0) this.nuevasEmergencias.update((n) => n + nuevas);
          }
          this.conocidos = new Set(lista.map((r) => r.id));
          this.reportes.set(lista);
          this.actualizado.set(new Date());
          this.cargado.set(true);
          this.error.set('');
        },
        error: (e) => {
          this.error.set(mensajeDeError(e));
          this.cargado.set(true);
        },
      });
  }
}
