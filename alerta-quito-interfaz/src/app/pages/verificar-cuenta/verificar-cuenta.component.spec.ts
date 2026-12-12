import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { VerificarCuentaComponent } from './verificar-cuenta.component';

describe('VerificarCuentaComponent', () => {
  let c: VerificarCuentaComponent;
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [VerificarCuentaComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(VerificarCuentaComponent);
    c = fixture.componentInstance;
    c.usuario = 'ana';
    fixture.detectChanges();
  });

  afterEach(() => {
    c.ngOnDestroy();
    http.verify();
  });

  it('solo acepta un código de 6 dígitos', () => {
    c.form.controls.codigo.setValue('12345');
    expect(c.form.invalid).toBeTrue();
    c.form.controls.codigo.setValue('12a456');
    expect(c.form.invalid).toBeTrue();
    c.form.controls.codigo.setValue('123456');
    expect(c.form.valid).toBeTrue();
  });

  it('con el código correcto marca la cuenta como verificada', () => {
    c.form.controls.codigo.setValue('123456');

    c.verificar();
    const r = http.expectOne('/api/auth/verificar-correo');
    expect(r.request.body).toEqual({ usuario: 'ana', codigo: '123456' });
    r.flush({ mensaje: 'Correo verificado. Ya puede iniciar sesión.' });

    expect(c.verificada()).toBeTrue();
    expect(c.mensaje()).toContain('Correo verificado');
  });

  it('con un código incorrecto muestra el error y deja reintentar', () => {
    c.form.controls.codigo.setValue('000000');

    c.verificar();
    http.expectOne('/api/auth/verificar-correo').flush({ mensaje: 'El código no es correcto. Le quedan 4 intentos.' }, { status: 400, statusText: 'Bad Request' });

    expect(c.verificada()).toBeFalse();
    expect(c.error()).toContain('Le quedan 4 intentos');
    expect(c.cargando()).toBeFalse();
  });

  it('reenviar pide un código nuevo y vuelve a esperar un minuto', () => {
    c.espera.set(0);

    c.reenviar();
    http.expectOne('/api/auth/reenviar-codigo').flush({ mensaje: 'Si la cuenta está pendiente de verificar, enviamos un código nuevo.' });

    expect(c.aviso()).toContain('enviamos un código nuevo');
    expect(c.espera()).toBe(60);
  });
});
