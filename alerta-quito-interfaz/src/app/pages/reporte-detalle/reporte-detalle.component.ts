import { DatePipe } from '@angular/common';
import { Component, Input, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { DomSanitizer, SafeUrl } from '@angular/platform-browser';
import { AlertasService } from '../../core/alertas.service';
import { ApiService } from '../../core/api.service';
import { AuthService } from '../../core/auth.service';
import { COLOR_PRIORIDAD, ETIQUETA_ESTADO, SIGUIENTES_ESTADOS, etiquetaEstado } from '../../core/etiquetas';
import { mensajeDeError } from '../../core/mensajes';
import { EstadoReporte, ReporteDetalle } from '../../core/modelos';
import { EstadoChipComponent, PrioridadChipComponent } from '../../shared/insignias.component';
import { MapaComponent, PuntoMapa } from '../../shared/mapa.component';

interface Foto {
  id: number;
  tipo: string;
  url: SafeUrl;
}

const ABIERTOS: EstadoReporte[] = ['REGISTRADO', 'EN_REVISION', 'EN_ATENCION'];

@Component({
  selector: 'app-reporte-detalle',
  standalone: true,
  imports: [DatePipe, FormsModule, RouterLink, MapaComponent, EstadoChipComponent, PrioridadChipComponent],
  template: `
    <div class="dashboard-section">
      <a class="btn btn-secondary btn-sm mb-3" [routerLink]="auth.tienePerfil('FUNCIO') ? '/bandeja' : '/mis-reportes'">
        <i class="fa fa-arrow-left me-1" aria-hidden="true"></i> Volver
      </a>

      @if (error() && !detalle()) {
        <div class="alert alert-danger" role="alert">{{ error() }}</div>
      }

      @if (detalle(); as d) {
        <div class="section-heading">
          <div>
            <h1>{{ d.reporte.tipoIncidente }}</h1>
            <p>
              Reporte <strong>{{ d.reporte.codigo }}</strong> - derivado a {{ d.entidadNombre }} -
              {{ d.reporte.fechaCreacion | date: 'dd/MM/yyyy HH:mm' }} - por {{ d.ciudadano }}
            </p>
          </div>
          <div class="d-flex gap-2">
            <app-prioridad-chip [prioridad]="d.reporte.prioridad" />
            <app-estado-chip [estado]="d.reporte.estado" />
          </div>
        </div>

        @if (d.reporte.sinRespuesta) {
          <div class="alert alert-warning d-flex flex-wrap align-items-center gap-2" role="status">
            <span>
              <i class="fa fa-clock-o me-2" aria-hidden="true"></i>
              @if (puedeGestionar()) {
                <strong>Sin respuesta desde hace {{ d.reporte.horasEspera }} h.</strong> Nadie ha tomado este reporte.
              } @else {
                <strong>Todavía no lo ha tomado nadie ({{ d.reporte.horasEspera }} h).</strong> La atención no está garantizada.
                Si es urgente, llame al 911.
              }
            </span>
            @if (!puedeGestionar()) {
              <a class="btn btn-danger btn-sm ms-auto" href="tel:911"><i class="fa fa-phone me-1" aria-hidden="true"></i>Llamar al 911</a>
            }
          </div>
        }

        @if (puedeGestionar() && siguientes().length > 0) {
          <section class="panel-accion" aria-labelledby="titulo-atender">
            <h2 id="titulo-atender" class="subtitulo-panel">Atender reporte</h2>
            <div class="row g-3">
              <div class="col-md-4">
                <label class="form-label" for="nuevoEstado">Nuevo estado</label>
                <select id="nuevoEstado" class="form-select" [(ngModel)]="nuevoEstado">
                  <option value="" disabled>Seleccione...</option>
                  @for (e of siguientes(); track e) {
                    <option [value]="e">{{ etiquetas[e] }}</option>
                  }
                </select>
              </div>
              <div class="col-md-8">
                <label class="form-label" for="comentario">
                  Comentario
                  @if (nuevoEstado === 'RECHAZADO') {
                    <span class="requerido">(obligatorio: indique el motivo)</span>
                  } @else {
                    <span class="opcional">(opcional)</span>
                  }
                </label>
                <input
                  id="comentario"
                  class="form-control"
                  [(ngModel)]="comentario"
                  maxlength="500"
                  [attr.aria-invalid]="errorCampo() === 'comentario'"
                />
              </div>
              @if (nuevoEstado === 'RECHAZADO') {
                <div class="col-md-4">
                  <label class="form-label" for="tipoRechazo">Se rechaza por <span class="requerido">(obligatorio)</span></label>
                  <select id="tipoRechazo" class="form-select" [(ngModel)]="tipoRechazo" [attr.aria-invalid]="errorCampo() === 'tipoRechazo'">
                    <option value="" disabled>Seleccione...</option>
                    <option value="FALSO">Reporte falso</option>
                    <option value="DUPLICADO">Reporte duplicado</option>
                  </select>
                </div>
                @if (tipoRechazo === 'DUPLICADO') {
                  <div class="col-md-8">
                    <label class="form-label" for="codigoOriginal">Código del reporte original <span class="requerido">(obligatorio)</span></label>
                    <input
                      id="codigoOriginal"
                      class="form-control"
                      [(ngModel)]="codigoOriginal"
                      maxlength="20"
                      placeholder="Ej: RQ-2026-000123"
                      [attr.aria-invalid]="errorCampo() === 'codigoOriginal'"
                    />
                  </div>
                } @else if (tipoRechazo === 'FALSO') {
                  <div class="col-md-8 d-flex align-items-end">
                    <p class="text-muted small mb-0">
                      Tres reportes falsos de una misma persona suspenden su cuenta y se avisa al administrador.
                    </p>
                  </div>
                }
              }
              @if (nuevoEstado === 'RESUELTO') {
                <div class="col-12">
                  <label class="form-label" for="fotoResolucion">Foto de la solución <span class="requerido">(obligatoria)</span></label>
                  <input
                    id="fotoResolucion"
                    class="form-control"
                    type="file"
                    accept="image/jpeg,image/png,image/webp"
                    [attr.aria-invalid]="errorCampo() === 'foto'"
                    (change)="elegirFoto($event)"
                  />
                </div>
              }
            </div>
            @if (error()) {
              <div class="alert alert-danger mt-3 mb-0" role="alert">{{ error() }}</div>
            }
            <div class="mt-3">
              <button
                class="btn btn-lg"
                [class.btn-primary]="nuevoEstado !== 'RECHAZADO'"
                [class.btn-danger]="nuevoEstado === 'RECHAZADO'"
                type="button"
                (click)="guardar()"
                [disabled]="!nuevoEstado || guardando()"
              >
                <i class="fa fa-save me-2" aria-hidden="true"></i>
                {{ guardando() ? 'Guardando...' : nuevoEstado === 'RECHAZADO' ? 'Rechazar reporte' : 'Actualizar estado' }}
              </button>
            </div>
          </section>
        }

        @if (d.reporte.descripcion) {
          <p>{{ d.reporte.descripcion }}</p>
        }
        <p class="text-muted">
          <i class="fa fa-map-marker me-1" aria-hidden="true"></i>
          {{ d.reporte.direccion || 'Sin dirección' }}@if (d.referencia) {
            - {{ d.referencia }}
          }
        </p>
        <app-mapa [puntos]="punto()" altura="230px" />

        @if (fotos().length > 0 || fotosFallidas() > 0) {
          <h2 class="subtitulo">Evidencias</h2>
          @if (fotosFallidas() > 0) {
            <p class="text-muted small" role="status">
              <i class="fa fa-exclamation-circle me-1" aria-hidden="true"></i>
              {{ fotosFallidas() === 1 ? 'Una foto no se pudo cargar.' : fotosFallidas() + ' fotos no se pudieron cargar.' }}
            </p>
          }
          <div class="fotos">
            @for (f of fotos(); track f.id) {
              <figure>
                <img [src]="f.url" [alt]="'Foto de ' + (f.tipo === 'CREACION' ? 'el incidente' : 'la resolución')" />
                <figcaption>{{ f.tipo === 'CREACION' ? 'Foto del reporte' : 'Foto de la resolución' }}</figcaption>
              </figure>
            }
          </div>
        }

        @if (puedeAdjuntar()) {
          <section class="panel-adjuntar" aria-labelledby="titulo-adjuntar">
            <h2 id="titulo-adjuntar" class="subtitulo-panel">Adjuntar la foto</h2>
            <p class="small text-muted mb-2">
              Este reporte se envió sin foto (se permite en emergencias). Si ya puede, agréguela: ayuda a quien lo atiende. Solo se
              puede subir una vez.
            </p>
            <div class="input-group">
              <input
                id="fotoTardia"
                class="form-control"
                type="file"
                accept="image/jpeg,image/png,image/webp"
                capture="environment"
                aria-label="Foto del incidente"
                (change)="elegirFotoTardia($event)"
              />
              <button class="btn btn-primary" type="button" (click)="adjuntar()" [disabled]="!fotoTardia || subiendo()">
                <i class="fa fa-upload me-1" aria-hidden="true"></i>{{ subiendo() ? 'Subiendo...' : 'Adjuntar' }}
              </button>
            </div>
            @if (errorAdjuntar()) {
              <div class="alert alert-danger mt-2 mb-0" role="alert">{{ errorAdjuntar() }}</div>
            }
          </section>
        }

        <h2 class="subtitulo">Seguimiento</h2>
        <ol class="linea-tiempo">
          @for (h of d.historial; track $index) {
            <li>
              <strong>{{ etiqueta(h.estadoNuevo) }}</strong>
              <small>{{ h.fecha | date: 'dd/MM/yyyy HH:mm' }} - {{ h.usuario }}</small>
              @if (h.comentario) {
                <span>{{ h.comentario }}</span>
              }
            </li>
          }
        </ol>
        <p class="small text-muted mb-0">
          La derivación a la entidad y su atención son simuladas en este sistema: no se despachan equipos reales.
        </p>
      }
    </div>
  `,
})
export class ReporteDetalleComponent implements OnInit, OnDestroy {
  /** Llega de la ruta /reporte/:id (withComponentInputBinding). */
  @Input() id!: string;

  readonly auth = inject(AuthService);
  private readonly api = inject(ApiService);
  private readonly alertas = inject(AlertasService);
  private readonly sanitizer = inject(DomSanitizer);

  readonly detalle = signal<ReporteDetalle | null>(null);
  readonly fotos = signal<Foto[]>([]);
  readonly error = signal('');
  readonly errorCampo = signal<'comentario' | 'foto' | 'tipoRechazo' | 'codigoOriginal' | ''>('');
  readonly guardando = signal(false);
  readonly subiendo = signal(false);
  readonly fotosFallidas = signal(0);
  readonly errorAdjuntar = signal('');
  readonly etiquetas = ETIQUETA_ESTADO;
  readonly etiqueta = etiquetaEstado;

  nuevoEstado: EstadoReporte | '' = '';
  comentario = '';
  tipoRechazo: 'FALSO' | 'DUPLICADO' | '' = '';
  codigoOriginal = '';
  fotoTardia: File | null = null;
  private fotoResolucion: File | null = null;
  private urls: string[] = [];

  readonly puedeGestionar = computed(() => this.auth.tienePerfil('FUNCIO'));
  readonly siguientes = computed<EstadoReporte[]>(() => {
    const d = this.detalle();
    return d ? SIGUIENTES_ESTADOS[d.reporte.estado] : [];
  });
  /** Solo quien envió el reporte, mientras siga abierto y no tenga la foto del reporte. */
  readonly puedeAdjuntar = computed(() => {
    const d = this.detalle();
    return (
      !!d &&
      this.auth.tienePerfil('CIUDAD') &&
      ABIERTOS.includes(d.reporte.estado) &&
      !d.evidencias.some((e) => e.tipo === 'CREACION')
    );
  });
  readonly punto = computed<PuntoMapa[]>(() => {
    const r = this.detalle()?.reporte;
    return r
      ? [{ lat: r.latitud, lng: r.longitud, titulo: r.tipoIncidente, color: COLOR_PRIORIDAD[r.prioridad] ?? '#607d8b' }]
      : [];
  });

  ngOnInit(): void {
    this.cargar();
  }

  ngOnDestroy(): void {
    this.liberarUrls();
  }

  elegirFoto(evento: Event): void {
    this.fotoResolucion = (evento.target as HTMLInputElement).files?.[0] ?? null;
  }

  elegirFotoTardia(evento: Event): void {
    this.fotoTardia = (evento.target as HTMLInputElement).files?.[0] ?? null;
    this.errorAdjuntar.set('');
  }

  adjuntar(): void {
    if (!this.fotoTardia) return;
    this.subiendo.set(true);
    this.errorAdjuntar.set('');
    this.api.adjuntarFoto(Number(this.id), this.fotoTardia).subscribe({
      next: (d) => {
        this.fotoTardia = null;
        this.subiendo.set(false);
        this.mostrar(d);
        this.alertas.exito('Foto adjuntada');
      },
      error: (e) => {
        this.errorAdjuntar.set(mensajeDeError(e));
        this.subiendo.set(false);
      },
    });
  }

  async guardar(): Promise<void> {
    if (!this.nuevoEstado) return;
    this.error.set('');
    this.errorCampo.set('');
    if (this.nuevoEstado === 'RECHAZADO' && !this.comentario.trim()) {
      this.errorCampo.set('comentario');
      this.error.set('Para rechazar el reporte escriba el motivo en el comentario.');
      return;
    }
    if (this.nuevoEstado === 'RECHAZADO' && !this.tipoRechazo) {
      this.errorCampo.set('tipoRechazo');
      this.error.set('Indique si el reporte se rechaza por falso o por duplicado.');
      return;
    }
    if (this.nuevoEstado === 'RECHAZADO' && this.tipoRechazo === 'DUPLICADO' && !this.codigoOriginal.trim()) {
      this.errorCampo.set('codigoOriginal');
      this.error.set('Para rechazar un duplicado escriba el código del reporte original.');
      return;
    }
    if (this.nuevoEstado === 'RESUELTO' && !this.fotoResolucion) {
      this.errorCampo.set('foto');
      this.error.set('Para resolver el reporte debe subir la foto de la solución.');
      return;
    }
    // Rechazar es definitivo: no se puede reabrir. Se pide confirmar antes.
    if (this.nuevoEstado === 'RECHAZADO') {
      const seguro = await this.alertas.confirmar({
        titulo: '¿Rechazar este reporte?',
        texto: 'Es definitivo: un reporte rechazado no se puede reabrir. El ciudadano verá el motivo que escribió.',
        boton: 'Sí, rechazar',
        peligro: true,
      });
      if (!seguro) return;
    }
    this.guardando.set(true);
    const rechazo =
      this.nuevoEstado === 'RECHAZADO' && this.tipoRechazo
        ? { motivo: this.tipoRechazo, codigoOriginal: this.codigoOriginal.trim().toUpperCase() }
        : undefined;
    this.api.cambiarEstado(Number(this.id), this.nuevoEstado, this.comentario.trim(), this.fotoResolucion, rechazo).subscribe({
      next: (d) => {
        this.nuevoEstado = '';
        this.comentario = '';
        this.tipoRechazo = '';
        this.codigoOriginal = '';
        this.fotoResolucion = null;
        this.guardando.set(false);
        this.mostrar(d);
        this.alertas.exito('Estado actualizado');
      },
      error: (e) => {
        this.error.set(mensajeDeError(e));
        this.guardando.set(false);
      },
    });
  }

  private cargar(): void {
    this.api.detalle(Number(this.id)).subscribe({
      next: (d) => this.mostrar(d),
      error: (e) => this.error.set(mensajeDeError(e)),
    });
  }

  private mostrar(d: ReporteDetalle): void {
    this.detalle.set(d);
    this.liberarUrls();
    this.fotos.set([]);
    this.fotosFallidas.set(0);
    for (const ev of d.evidencias) {
      this.api.archivoEvidencia(d.reporte.id, ev.id).subscribe({
        next: (blob) => {
          const url = URL.createObjectURL(blob);
          this.urls.push(url);
          this.fotos.update((f) => [...f, { id: ev.id, tipo: ev.tipo, url: this.sanitizer.bypassSecurityTrustUrl(url) }]); // NOSONAR: url blob: creada aqui con URL.createObjectURL, no viene de texto del usuario
        },
        error: () => this.fotosFallidas.update((n) => n + 1),
      });
    }
  }

  private liberarUrls(): void {
    this.urls.forEach((u) => URL.revokeObjectURL(u));
    this.urls = [];
  }
}
