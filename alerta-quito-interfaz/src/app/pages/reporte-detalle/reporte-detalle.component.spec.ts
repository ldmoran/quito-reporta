import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AlertasService } from '../../core/alertas.service';
import { AuthService } from '../../core/auth.service';
import { ReporteDetalle } from '../../core/modelos';
import { AlertasFalso } from '../../testing/alertas-falso';
import { ReporteDetalleComponent } from './reporte-detalle.component';

function detalle(estado: ReporteDetalle['reporte']['estado'], conFoto: boolean): ReporteDetalle {
  return {
    reporte: {
      id: 1,
      codigo: 'RQ-2026-000001',
      tipoIncidente: 'Bache',
      entidad: 'EPMMOP',
      prioridad: 3,
      estado,
      descripcion: null,
      latitud: -0.2,
      longitud: -78.5,
      direccion: 'Av. Colón',
      fechaCreacion: '2026-12-11T10:00:00',
      fechaActualizacion: '2026-12-11T10:00:00',
      sinRespuesta: false,
      horasEspera: 0,
      esEmergencia: false,
    },
    referencia: null,
    ciudadano: 'Ana',
    entidadNombre: 'Movilidad',
    historial: [],
    evidencias: conFoto ? [{ id: 5, tipo: 'CREACION', nombreArchivo: 'a.jpg', subidoPor: 'ana', fecha: '2026-12-11T10:00:00' }] : [],
  } as unknown as ReporteDetalle;
}

function preparar(perfil: 'FUNCIO' | 'CIUDAD', d: ReporteDetalle) {
  const alertas = new AlertasFalso();
  TestBed.configureTestingModule({
    imports: [ReporteDetalleComponent],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AlertasService, useValue: alertas },
      { provide: AuthService, useValue: { tienePerfil: (p: string) => p === perfil } },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(ReporteDetalleComponent);
  const c = fixture.componentInstance;
  c.id = '1';
  fixture.detectChanges();
  http.expectOne('/api/reportes/1').flush(d);
  return { c, http, alertas };
}

describe('ReporteDetalleComponent: rechazo con motivo y foto tardía', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('rechazar exige el motivo y no llama al servidor sin él', async () => {
    const { c, http } = preparar('FUNCIO', detalle('REGISTRADO', true));
    http.expectOne('/api/reportes/1/evidencias/5/archivo').flush(new Blob());
    c.nuevoEstado = 'RECHAZADO';
    c.comentario = '   ';

    await c.guardar();

    expect(c.errorCampo()).toBe('comentario');
    expect(c.error()).toContain('motivo');
    http.expectNone('/api/reportes/1/estado');
  });

  it('rechazar exige decir si es falso o duplicado, y el código del original si es duplicado', async () => {
    const { c, http } = preparar('FUNCIO', detalle('REGISTRADO', true));
    http.expectOne('/api/reportes/1/evidencias/5/archivo').flush(new Blob());
    c.nuevoEstado = 'RECHAZADO';
    c.comentario = 'no corresponde';

    await c.guardar();
    expect(c.errorCampo()).toBe('tipoRechazo');

    c.tipoRechazo = 'DUPLICADO';
    c.codigoOriginal = '  ';
    await c.guardar();
    expect(c.errorCampo()).toBe('codigoOriginal');
    http.expectNone('/api/reportes/1/estado');
  });

  it('rechazar con motivo pide confirmación y manda el estado', async () => {
    const { c, http, alertas } = preparar('FUNCIO', detalle('REGISTRADO', true));
    http.expectOne('/api/reportes/1/evidencias/5/archivo').flush(new Blob());
    c.nuevoEstado = 'RECHAZADO';
    c.comentario = 'Es un duplicado del RQ-2026-000002';
    c.tipoRechazo = 'DUPLICADO';
    c.codigoOriginal = 'rq-2026-000002';

    const accion = c.guardar();
    await Promise.resolve();
    const r = http.expectOne('/api/reportes/1/estado');
    expect((r.request.body as FormData).get('estado')).toBe('RECHAZADO');
    expect((r.request.body as FormData).get('comentario')).toBe('Es un duplicado del RQ-2026-000002');
    expect((r.request.body as FormData).get('motivo')).toBe('DUPLICADO');
    expect((r.request.body as FormData).get('codigoOriginal')).toBe('RQ-2026-000002');
    r.flush(detalle('RECHAZADO', true));
    await accion;

    expect(alertas.confirmar).toHaveBeenCalled();
    http.expectOne('/api/reportes/1/evidencias/5/archivo').flush(new Blob());
  });

  it('si no confirma el rechazo no se manda nada', async () => {
    const { c, http, alertas } = preparar('FUNCIO', detalle('REGISTRADO', true));
    http.expectOne('/api/reportes/1/evidencias/5/archivo').flush(new Blob());
    alertas.confirmacion = false;
    c.nuevoEstado = 'RECHAZADO';
    c.comentario = 'motivo';
    c.tipoRechazo = 'FALSO';

    await c.guardar();

    http.expectNone('/api/reportes/1/estado');
  });

  it('el ciudadano puede adjuntar la foto si su reporte de emergencia no la tiene', () => {
    const { c } = preparar('CIUDAD', detalle('REGISTRADO', false));

    expect(c.puedeAdjuntar()).toBeTrue();
  });

  it('no se ofrece adjuntar si ya tiene foto, está cerrado o quien mira es el funcionario', () => {
    expect(preparar('CIUDAD', detalle('RESUELTO', false)).c.puedeAdjuntar()).toBeFalse();
    TestBed.resetTestingModule();
    const conFoto = preparar('CIUDAD', detalle('REGISTRADO', true));
    conFoto.http.expectOne('/api/reportes/1/evidencias/5/archivo').flush(new Blob());
    expect(conFoto.c.puedeAdjuntar()).toBeFalse();
    TestBed.resetTestingModule();
    expect(preparar('FUNCIO', detalle('REGISTRADO', false)).c.puedeAdjuntar()).toBeFalse();
  });
});
