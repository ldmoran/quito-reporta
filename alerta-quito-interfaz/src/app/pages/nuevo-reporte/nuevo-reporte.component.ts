import { Component, OnDestroy, OnInit, ViewChild, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { DictadoService, SesionDictado } from '../../core/dictado.service';
import { iconoTipo } from '../../core/etiquetas';
import { GeocodificacionService, Lugar } from '../../core/geocodificacion.service';
import { mensajeDeError } from '../../core/mensajes';
import { ReporteDetalle, ReportesCercanos, TipoIncidente } from '../../core/modelos';
import { Coordenada, MapaComponent, estaEnQuito } from '../../shared/mapa.component';

const TIPOS_FOTO = ['image/jpeg', 'image/png', 'image/webp'];
const MAX_BYTES = 5 * 1024 * 1024;
const MAX_DETALLE = 500;

@Component({
  selector: 'app-nuevo-reporte',
  standalone: true,
  imports: [FormsModule, RouterLink, MapaComponent],
  template: `
    <div class="dashboard-section reporte-flujo">
      @if (enviado(); as env) {
        <div class="exito-reporte" role="status">
          <span class="exito-icono"><i class="fa fa-check" aria-hidden="true"></i></span>
          <h1 class="titulo-exito">Su reporte fue enviado</h1>
          <p class="codigo-reporte">{{ env.reporte.codigo }}</p>
          <p class="mb-3">
            Quedó registrado y se derivó, de forma simulada, a {{ env.entidadNombre }}. Consulte su estado en
            <strong>Mis reportes</strong>. La atención no está garantizada: si hay peligro, llame al <a href="tel:911">911</a>.
          </p>
          @if (env.reporte.esEmergencia) {
            <a class="btn btn-danger btn-lg btn-911 mb-3" href="tel:911">
              <i class="fa fa-phone me-2" aria-hidden="true"></i>Llamar al 911
            </a>
          }
          @if (env.evidencias.length === 0) {
            <p class="small text-muted mb-3">
              Lo enviamos sin foto, como se permite en una emergencia. Cuando pueda, adjúntela desde <strong>Ver mi reporte</strong>.
            </p>
          }
          <div class="d-flex flex-wrap justify-content-center gap-2">
            <a class="btn btn-primary btn-lg" [routerLink]="['/reporte', env.reporte.id]">Ver mi reporte</a>
            <button type="button" class="btn btn-secondary btn-lg" (click)="reportarOtro()">Reportar otro incidente</button>
          </div>
        </div>
      } @else {
        <div class="section-heading">
          <div>
            <h1>Nuevo reporte</h1>
            <p>Tres pasos cortos. Se registra y se deriva a la entidad responsable (derivación simulada).</p>
          </div>
        </div>

        <ol class="pasos" aria-label="Progreso del reporte">
          @for (p of pasos; track p.n) {
            <li [class.activo]="paso() === p.n" [class.hecho]="paso() > p.n" [attr.aria-current]="paso() === p.n ? 'step' : null">
              <span class="num">
                @if (paso() > p.n) {
                  <i class="fa fa-check" aria-hidden="true"></i><span class="visually-hidden">Completado: </span>
                } @else {
                  {{ p.n }}
                }
              </span>
              <span class="txt">{{ p.titulo }}</span>
            </li>
          }
        </ol>

        @switch (paso()) {
          @case (1) {
            <div class="aviso-911" role="note">
              <i class="fa fa-phone" aria-hidden="true"></i>
              <span>¿Hay peligro ahora? Llame al <a href="tel:911"><strong>911</strong></a>. Este reporte no reemplaza una llamada de emergencia.</span>
            </div>

            <h2 id="titulo-paso" class="paso-titulo" tabindex="-1">¿Qué está pasando?</h2>
            <div class="rejilla-tipos" role="radiogroup" aria-label="Tipo de incidente" [attr.aria-invalid]="campoError() === 'tipo'">
              @for (t of tipos(); track t.id) {
                <button
                  type="button"
                  role="radio"
                  class="tipo-opcion"
                  [class.elegido]="tipo()?.id === t.id"
                  [class.emergencia]="t.esEmergencia"
                  [attr.aria-checked]="tipo()?.id === t.id"
                  (click)="elegirTipo(t)"
                >
                  <i [class]="icono(t.nombre)" aria-hidden="true"></i>
                  <span class="fw-semibold">{{ t.nombre }}</span>
                  @if (t.esEmergencia) {
                    <span class="etiqueta prioridad-1">Emergencia</span>
                  }
                </button>
              }
            </div>
            @if (tipo(); as t) {
              <p class="se-enviara">
                <i class="fa fa-paper-plane-o" aria-hidden="true"></i>
                Se derivará a {{ t.entidadNombre }}.@if (t.esEmergencia) {
                  <strong> Se trata como emergencia: aparece primero en su bandeja.</strong>
                }
              </p>
              @if (t.esEmergencia) {
                <a class="btn btn-danger btn-lg btn-911" href="tel:911">
                  <i class="fa fa-phone me-2" aria-hidden="true"></i>Llamar al 911
                </a>
                <p class="small text-muted mt-2 mb-0">
                  Se abre el teléfono con el 911 ya escrito; usted decide si llama. Luego puede seguir con el reporte: en una
                  emergencia no hace falta la foto.
                </p>
              }
            }
          }

          @case (2) {
            <h2 id="titulo-paso" class="paso-titulo" tabindex="-1">¿Dónde ocurrió?</h2>
            <button type="button" class="btn btn-primary btn-lg btn-ubicacion" (click)="usarMiUbicacion()">
              <i class="fa fa-crosshairs me-2" aria-hidden="true"></i>Usar mi ubicación actual
            </button>
            <p class="separador-o"><span>o busque una dirección, o toque el mapa</span></p>

            <div class="input-group mb-2">
              <input
                id="direccion"
                class="form-control"
                [ngModel]="direccion"
                (ngModelChange)="alEscribirDireccion($event)"
                (keydown.enter)="$event.preventDefault(); buscarDireccion()"
                maxlength="250"
                placeholder="Ej.: Av. 10 de Agosto y Colón"
                aria-label="Dirección o calles cercanas"
              />
              <button type="button" class="btn btn-primary" (click)="buscarDireccion()" [disabled]="buscando() || !direccion.trim()">
                <i class="fa fa-search me-1" aria-hidden="true"></i>{{ buscando() ? 'Buscando...' : 'Buscar' }}
              </button>
            </div>

            @if (sugerencias().length > 1) {
              <div class="list-group mb-2" role="listbox" aria-label="Resultados de la búsqueda">
                @for (s of sugerencias(); track $index) {
                  <button type="button" class="list-group-item list-group-item-action" role="option" (click)="elegirSugerencia(s)">
                    <i class="fa fa-map-marker me-2" aria-hidden="true"></i>{{ s.direccion }}
                    @if (s.referencia) {
                      <small class="text-muted"> - {{ s.referencia }}</small>
                    }
                  </button>
                }
              </div>
            }
            @if (avisoUbicacion()) {
              <div class="text-muted small mb-2" role="status">{{ avisoUbicacion() }}</div>
            }

            <app-mapa [seleccionable]="true" [seleccion]="ubicacion()" (seleccionado)="elegirUbicacion($event)" altura="300px" />
            <p class="estado-ubicacion" [class.lista]="ubicacion()" role="status">
              @if (ubicacion()) {
                <i class="fa fa-check-circle me-1" aria-hidden="true"></i>Lugar marcado{{ direccion ? ': ' + direccion : '' }}
              } @else {
                <i class="fa fa-map-marker me-1" aria-hidden="true"></i>Todavía no marcó el lugar.
              }
            </p>

            <label class="form-label" for="referencia">Referencia (opcional)</label>
            <input
              id="referencia"
              class="form-control"
              [ngModel]="referencia"
              (ngModelChange)="referencia = $event; referenciaEditada = true"
              maxlength="250"
              placeholder="Ej.: frente al parque"
            />
          }

          @case (3) {
            <h2 id="titulo-paso" class="paso-titulo" tabindex="-1">Foto y detalle</h2>
            @if (cercanos(); as c) {
              @if (c.cantidad > 0) {
                <div class="alert alert-warning" role="status">
                  <strong>
                    Ya hay {{ c.cantidad }} {{ c.cantidad === 1 ? 'reporte abierto' : 'reportes abiertos' }} de este tipo a menos de
                    {{ c.metros }} m.
                  </strong>
                  Si es el mismo incidente, no hace falta enviar otro. Si es distinto, continúe.
                </div>
              }
            }
            <label class="form-label" for="foto">
              Foto del incidente
              @if (tipo()?.esEmergencia) {
                <span class="opcional">(opcional en emergencias)</span>
              } @else {
                <span class="requerido">(obligatoria)</span>
              }
            </label>
            <input
              id="foto"
              class="form-control"
              type="file"
              accept="image/jpeg,image/png,image/webp"
              capture="environment"
              [attr.aria-invalid]="campoError() === 'foto'"
              aria-describedby="ayuda-foto"
              (change)="elegirFoto($event)"
            />
            <div id="ayuda-foto" class="form-text">
              @if (tipo()?.esEmergencia) {
                En una emergencia no pierda tiempo: envíe el reporte ya y adjunte la foto después si puede.
              } @else {
                JPG, PNG o WEBP, máximo 5 MB. Desde el celular puede tomarla en el momento.
              }
              Quitamos de la foto los datos ocultos (como el GPS de la cámara); el lugar queda solo en el reporte.
            </div>
            @if (vistaPrevia()) {
              <img class="foto-previa" [src]="vistaPrevia()" alt="Vista previa de la foto del incidente" />
            }

            <label class="form-label mt-3" for="descripcion">Detalle (opcional)</label>
            <div class="input-group">
              <textarea
                id="descripcion"
                class="form-control"
                [(ngModel)]="descripcion"
                [readOnly]="dictando()"
                [maxLength]="maxDetalle"
                rows="3"
                placeholder="Escriba o dicte qué está pasando"
              ></textarea>
              @if (dictado.disponible) {
                <button
                  type="button"
                  class="btn"
                  [class.btn-danger]="dictando()"
                  [class.btn-secondary]="!dictando()"
                  (click)="alternarDictado()"
                  [attr.aria-pressed]="dictando()"
                  [attr.aria-label]="dictando() ? 'Detener el dictado' : 'Dictar el detalle por voz'"
                >
                  <i [class]="dictando() ? 'fa fa-stop' : 'fa fa-microphone'" aria-hidden="true"></i>
                </button>
              }
            </div>
            <div class="d-flex justify-content-between small text-muted mt-1">
              <span role="status">
                @if (dictando()) {
                  <span class="indicador-grabando"></span> Escuchando... hable ahora y pulse el botón rojo para terminar.
                } @else if (!dictado.disponible) {
                  El dictado por voz no está disponible en este navegador (use Chrome o Edge).
                } @else {
                  Pulse el micrófono y cuente qué pasa; el texto se escribe solo.
                }
              </span>
              <span>{{ descripcion.length }}/{{ maxDetalle }}</span>
            </div>
            @if (errorDictado()) {
              <div class="text-danger small mt-1" role="alert">{{ errorDictado() }}</div>
            }

            <dl class="resumen-envio">
              <dt>Incidente</dt>
              <dd>{{ tipo()?.nombre }}</dd>
              <dt>Lugar</dt>
              <dd>{{ direccion || 'Punto marcado en el mapa' }}</dd>
              <dt>Se derivará a</dt>
              <dd>{{ tipo()?.entidadNombre }}</dd>
            </dl>
          }
        }

        @if (error()) {
          <div id="error-paso" class="alert alert-danger mt-3 mb-0" role="alert">
            <i class="fa fa-exclamation-circle me-2" aria-hidden="true"></i>{{ error() }}
          </div>
        }

        <div class="barra-acciones">
          @if (paso() > 1) {
            <button type="button" class="btn btn-secondary btn-lg" (click)="irAPaso(paso() - 1)" [disabled]="enviando()">
              <i class="fa fa-arrow-left me-2" aria-hidden="true"></i>Atrás
            </button>
          }
          @if (paso() < 3) {
            <button type="button" class="btn btn-primary btn-lg ms-auto" (click)="continuar()">
              Continuar<i class="fa fa-arrow-right ms-2" aria-hidden="true"></i>
            </button>
          } @else {
            <button class="btn btn-primary btn-lg ms-auto" type="button" (click)="enviar()" [disabled]="enviando()">
              <i class="fa fa-paper-plane me-2" aria-hidden="true"></i>{{ enviando() ? 'Enviando...' : 'Enviar reporte' }}
            </button>
          }
        </div>
      }
    </div>
  `,
})
export class NuevoReporteComponent implements OnInit, OnDestroy {
  private readonly api = inject(ApiService);
  private readonly geo = inject(GeocodificacionService);
  readonly dictado = inject(DictadoService);

  @ViewChild(MapaComponent) private mapa?: MapaComponent;

  readonly tipos = signal<TipoIncidente[]>([]);
  readonly tipo = signal<TipoIncidente | null>(null);
  readonly ubicacion = signal<Coordenada | null>(null);
  readonly vistaPrevia = signal('');
  readonly error = signal('');
  readonly enviando = signal(false);
  readonly buscando = signal(false);
  readonly sugerencias = signal<Lugar[]>([]);
  readonly avisoUbicacion = signal('');
  readonly dictando = signal(false);
  readonly errorDictado = signal('');
  readonly paso = signal(1);
  readonly enviado = signal<ReporteDetalle | null>(null);
  /** Campo que falló la última validación: se marca con aria-invalid y el aviso sale junto a los botones. */
  readonly campoError = signal<'tipo' | 'ubicacion' | 'foto' | ''>('');
  readonly cercanos = signal<ReportesCercanos | null>(null);
  readonly pasos = [
    { n: 1, titulo: 'Qué pasó' },
    { n: 2, titulo: 'Dónde' },
    { n: 3, titulo: 'Foto y envío' },
  ];

  direccion = '';
  referencia = '';
  descripcion = '';
  readonly maxDetalle = MAX_DETALLE;
  /** Si la persona escribió la dirección o la referencia, el mapa ya no las pisa. */
  private direccionEditada = false;
  referenciaEditada = false;

  private foto: File | null = null;
  private consulta?: Subscription;
  private sesionDictado: SesionDictado | null = null;

  readonly icono = iconoTipo;

  ngOnInit(): void {
    this.api.tiposIncidente().subscribe({
      next: (t) => this.tipos.set(t),
      error: (e) => this.error.set(mensajeDeError(e)),
    });
  }

  ngOnDestroy(): void {
    this.liberarVistaPrevia();
    this.consulta?.unsubscribe();
    this.sesionDictado?.detener();
  }

  // ------------------------------------------------------------ ubicación

  alEscribirDireccion(texto: string): void {
    this.direccion = texto;
    this.direccionEditada = true;
    this.sugerencias.set([]);
  }

  /** Clic en el mapa: marca el punto y rellena la dirección y la referencia. */
  elegirUbicacion(c: Coordenada, centrar = false): void {
    this.error.set('');
    this.sugerencias.set([]);
    if (!estaEnQuito(c.lat, c.lng)) {
      this.avisoUbicacion.set('');
      this.error.set('La ubicación debe estar dentro de Quito.');
      return;
    }
    this.ubicacion.set(c);
    if (centrar) this.mapa?.centrarEn(c);
    this.autocompletarDesde(c);
  }

  private autocompletarDesde(c: Coordenada): void {
    this.consulta?.unsubscribe();
    this.avisoUbicacion.set('Obteniendo la dirección...');
    this.consulta = this.geo.direccionDe(c.lat, c.lng).subscribe({
      next: (lugar) => {
        this.aplicarLugar(lugar);
        this.avisoUbicacion.set(lugar.direccion ? 'Dirección completada automáticamente. Puede corregirla.' : '');
      },
      error: () => this.avisoUbicacion.set('No se pudo obtener la dirección automáticamente. Escríbala usted.'),
    });
  }

  private aplicarLugar(lugar: Lugar): void {
    if (!this.direccionEditada && lugar.direccion) this.direccion = lugar.direccion;
    if (!this.referenciaEditada && lugar.referencia) this.referencia = lugar.referencia;
  }

  /** Busca la dirección escrita y la ubica en el mapa. */
  buscarDireccion(): void {
    const texto = this.direccion.trim();
    if (!texto) return;
    this.consulta?.unsubscribe();
    this.buscando.set(true);
    this.sugerencias.set([]);
    this.avisoUbicacion.set('');
    this.consulta = this.geo.buscar(texto).subscribe({
      next: (lista) => {
        this.buscando.set(false);
        if (lista.length === 0) {
          this.avisoUbicacion.set('No se encontró esa dirección en Quito. Pruebe con otra calle o marque el punto en el mapa.');
        } else if (lista.length === 1) {
          this.elegirSugerencia(lista[0]);
        } else {
          this.sugerencias.set(lista);
          this.avisoUbicacion.set('Se encontraron varias coincidencias: elija una.');
        }
      },
      error: () => {
        this.buscando.set(false);
        this.avisoUbicacion.set('No se pudo buscar la dirección ahora. Marque el punto en el mapa.');
      },
    });
  }

  elegirSugerencia(lugar: Lugar): void {
    this.sugerencias.set([]);
    if (!estaEnQuito(lugar.lat, lugar.lng)) {
      this.avisoUbicacion.set('Ese resultado está fuera de Quito.');
      return;
    }
    const punto = { lat: lugar.lat, lng: lugar.lng };
    this.ubicacion.set(punto);
    this.mapa?.centrarEn(punto);
    if (lugar.direccion) this.direccion = lugar.direccion;
    this.direccionEditada = false;
    if (!this.referenciaEditada && lugar.referencia) this.referencia = lugar.referencia;
    this.avisoUbicacion.set('Ubicación marcada en el mapa. Puede mover el punto haciendo clic en otro lugar.');
    this.error.set('');
  }

  usarMiUbicacion(): void {
    if (!navigator.geolocation) {
      this.error.set('Su navegador no permite obtener la ubicación. Márquela en el mapa.');
      return;
    }
    this.avisoUbicacion.set('Obteniendo su ubicación...');
    navigator.geolocation.getCurrentPosition(
      (p) => this.elegirUbicacion({ lat: p.coords.latitude, lng: p.coords.longitude }, true),
      () => {
        this.avisoUbicacion.set('');
        this.error.set('No se pudo obtener su ubicación. Permita el acceso o márquela en el mapa.');
      },
      { enableHighAccuracy: true, timeout: 15000 },
    );
  }

  // ------------------------------------------------------------ dictado

  alternarDictado(): void {
    if (this.dictando()) {
      this.sesionDictado?.detener();
      return;
    }
    this.errorDictado.set('');
    const base = this.descripcion.trim();
    this.sesionDictado = this.dictado.iniciar({
      alTexto: (confirmado, provisional) => {
        const dictado = [confirmado, provisional].filter(Boolean).join(' ');
        this.descripcion = this.capitalizar([base, dictado].filter(Boolean).join(' ')).slice(0, MAX_DETALLE);
      },
      alTerminar: (error) => {
        this.dictando.set(false);
        this.sesionDictado = null;
        if (error) this.errorDictado.set(error);
      },
    });
    this.dictando.set(this.sesionDictado !== null);
  }

  private capitalizar(texto: string): string {
    return texto ? texto.charAt(0).toUpperCase() + texto.slice(1) : texto;
  }

  // ------------------------------------------------------------ foto y envío

  elegirFoto(evento: Event): void {
    const archivo = (evento.target as HTMLInputElement).files?.[0] ?? null;
    this.liberarVistaPrevia();
    this.foto = null;
    if (!archivo) return;
    if (!TIPOS_FOTO.includes(archivo.type)) {
      this.fallar('foto', 'La foto debe ser JPG, PNG o WEBP.');
      return;
    }
    if (archivo.size > MAX_BYTES) {
      this.fallar('foto', 'La foto supera el tamaño máximo de 5 MB.');
      return;
    }
    this.error.set('');
    this.campoError.set('');
    this.foto = archivo;
    this.vistaPrevia.set(URL.createObjectURL(archivo));
  }

  elegirTipo(t: TipoIncidente): void {
    this.tipo.set(t);
    this.error.set('');
    this.campoError.set('');
  }

  /** Valida solo el paso actual y avanza; el aviso sale junto a los botones y se lleva la vista hasta él. */
  continuar(): void {
    if (this.paso() === 1 && !this.tipo()) return this.fallar('tipo', 'Elija qué está pasando para continuar.');
    if (this.paso() === 2) {
      const u = this.ubicacion();
      if (!u) return this.fallar('ubicacion', 'Marque el lugar en el mapa o use su ubicación para continuar.');
      if (!estaEnQuito(u.lat, u.lng)) return this.fallar('ubicacion', 'La ubicación debe estar dentro de Quito.');
    }
    this.irAPaso(this.paso() + 1);
  }

  irAPaso(n: number): void {
    this.error.set('');
    this.campoError.set('');
    this.paso.set(n);
    if (n === 3) this.consultarCercanos();
    // El mapa y el formulario cambian de lugar: se lleva el foco al título del paso para lectores de pantalla y teclado.
    setTimeout(() => {
      const titulo = document.getElementById('titulo-paso');
      titulo?.focus({ preventScroll: true });
      titulo?.scrollIntoView({ block: 'start' });
    });
  }

  /** Aviso de posible duplicado: no bloquea, solo informa. Si falla la consulta, simplemente no se muestra. */
  private consultarCercanos(): void {
    const t = this.tipo();
    const u = this.ubicacion();
    this.cercanos.set(null);
    if (!t || !u) return;
    this.api.reportesCercanos(t.id, Number(u.lat.toFixed(6)), Number(u.lng.toFixed(6))).subscribe({
      next: (c) => this.cercanos.set(c),
      error: () => this.cercanos.set(null),
    });
  }

  reportarOtro(): void {
    this.enviado.set(null);
    this.cercanos.set(null);
    this.tipo.set(null);
    this.ubicacion.set(null);
    this.direccion = '';
    this.referencia = '';
    this.descripcion = '';
    this.direccionEditada = false;
    this.referenciaEditada = false;
    this.foto = null;
    this.liberarVistaPrevia();
    this.sugerencias.set([]);
    this.avisoUbicacion.set('');
    this.error.set('');
    this.campoError.set('');
    this.paso.set(1);
  }

  private fallar(campo: 'tipo' | 'ubicacion' | 'foto', mensaje: string): void {
    this.campoError.set(campo);
    this.error.set(mensaje);
    setTimeout(() => document.getElementById('error-paso')?.scrollIntoView({ block: 'center' }));
  }

  enviar(): void {
    const tipo = this.tipo();
    const ubicacion = this.ubicacion();
    if (!tipo) {
      this.irAPaso(1);
      return this.fallar('tipo', 'Elija qué está pasando.');
    }
    if (!ubicacion || !estaEnQuito(ubicacion.lat, ubicacion.lng)) {
      this.irAPaso(2);
      return this.fallar('ubicacion', 'Marque el lugar en el mapa, dentro de Quito.');
    }
    // Una emergencia no espera por la foto: se envía igual y se puede adjuntar después.
    if (!this.foto && !tipo.esEmergencia) {
      return this.fallar('foto', 'Falta la foto: adjunte una foto del incidente para enviar el reporte.');
    }

    this.sesionDictado?.detener();
    this.enviando.set(true);
    this.error.set('');
    this.campoError.set('');
    this.api
      .crearReporte(
        {
          idTipoIncidente: tipo.id,
          descripcion: this.descripcion.trim(),
          latitud: Number(ubicacion.lat.toFixed(6)),
          longitud: Number(ubicacion.lng.toFixed(6)),
          direccion: this.direccion.trim(),
          referencia: this.referencia.trim(),
        },
        this.foto,
      )
      .subscribe({
        next: (r) => {
          this.enviando.set(false);
          this.enviado.set(r);
          setTimeout(() => window.scrollTo?.({ top: 0 }));
        },
        error: (e) => {
          this.error.set(mensajeDeError(e));
          this.enviando.set(false);
        },
      });
  }

  private liberarVistaPrevia(): void {
    const url = this.vistaPrevia();
    if (url) URL.revokeObjectURL(url);
    this.vistaPrevia.set('');
  }
}
