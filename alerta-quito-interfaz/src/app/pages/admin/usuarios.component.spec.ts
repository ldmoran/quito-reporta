import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed, fakeAsync, tick } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AlertasService } from '../../core/alertas.service';
import { UsuarioAdmin } from '../../core/modelos';
import { AlertasFalso } from '../../testing/alertas-falso';
import { UsuariosComponent } from './usuarios.component';

const ANA: UsuarioAdmin = {
  usuario: 'ana.perez',
  nombreCompleto: 'Ana Pérez',
  correo: 'ana@x.ec',
  perfiles: ['CIUDAD'],
  activo: true,
  bloqueado: true,
  correoVerificado: true,
};

describe('UsuariosComponent (buscador)', () => {
  let fixture: ComponentFixture<UsuariosComponent>;
  let c: UsuariosComponent;
  let http: HttpTestingController;
  let alertas: AlertasFalso;

  const consultaInicial = () => http.expectOne((r) => r.url === '/api/admin/usuarios');

  beforeEach(async () => {
    alertas = new AlertasFalso();
    await TestBed.configureTestingModule({
      imports: [UsuariosComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: AlertasService, useValue: alertas }],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(UsuariosComponent);
    c = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('al abrir carga la lista de usuarios sin filtro', () => {
    const r = consultaInicial();
    expect(r.request.params.get('q')).toBe('');
    r.flush([ANA]);

    expect(c.usuarios().length).toBe(1);
    expect(c.perfil(ANA)).toBe('Ciudadano');
  });

  it('al escribir espera un momento y consulta con el texto', fakeAsync(() => {
    consultaInicial().flush([]);

    c.buscar('ana');
    tick(100);
    http.expectNone((r) => r.url === '/api/admin/usuarios');
    tick(300);
    const r = consultaInicial();

    expect(r.request.params.get('q')).toBe('ana');
    r.flush([ANA]);
    expect(c.usuarios()).toEqual([ANA]);
  }));

  it('muestra el error de carga', () => {
    consultaInicial().flush({ mensaje: 'Sin permiso' }, { status: 403, statusText: 'Forbidden' });

    expect(c.errorCarga()).not.toBe('');
  });

  it('desbloquear avisa con un mensaje breve y recarga la lista', async () => {
    consultaInicial().flush([ANA]);

    const accion = c.desbloquear(ANA);
    http.expectOne('/api/admin/usuarios/ana.perez/desbloquear').flush(null, { status: 204, statusText: 'No Content' });
    await accion;
    consultaInicial().flush([{ ...ANA, bloqueado: false }]);

    expect(alertas.exito).toHaveBeenCalledWith('ana.perez fue desbloqueado.');
    expect(c.usuarios()[0].bloqueado).toBeFalse();
  });

  it('un error al desbloquear se muestra en una ventana', async () => {
    consultaInicial().flush([ANA]);

    const accion = c.desbloquear(ANA);
    http.expectOne('/api/admin/usuarios/ana.perez/desbloquear').flush({ mensaje: 'Usuario inexistente: ana.perez' }, { status: 404, statusText: 'Not Found' });
    await accion;

    expect(alertas.error).toHaveBeenCalledWith('Usuario inexistente: ana.perez');
  });

  it('restablecer pide confirmación y muestra la clave temporal', async () => {
    consultaInicial().flush([ANA]);

    const accion = c.restablecer(ANA);
    await Promise.resolve();
    http.expectOne('/api/admin/usuarios/ana.perez/restablecer-password').flush({ usuario: 'ana.perez', passwordTemporal: 'Otra#98765xy', correoEnviado: false });
    await accion;

    expect(alertas.confirmar).toHaveBeenCalled();
    expect(alertas.credencial).toHaveBeenCalledWith({ usuario: 'ana.perez', clave: 'Otra#98765xy', correoEnviado: false });
  });

  it('si no confirma no restablece', async () => {
    consultaInicial().flush([ANA]);
    alertas.confirmacion = false;

    await c.restablecer(ANA);

    http.expectNone((r) => r.url.includes('restablecer-password'));
  });
});
