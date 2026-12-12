import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AsistenteComponent } from './asistente.component';

const INICIO = {
  respuesta: 'Hola, soy el asistente de Alerta Quito.',
  tema: null,
  sugerencias: ['¿Cómo reporto un incidente?', '¿Qué hago si es una emergencia?'],
  emergencia: false,
};

describe('AsistenteComponent', () => {
  let fixture: ComponentFixture<AsistenteComponent>;
  let c: AsistenteComponent;
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AsistenteComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AsistenteComponent);
    c = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  const abrir = () => {
    c.alternar();
    http.expectOne('/chatbot/api/chatbot/inicio').flush(INICIO);
    fixture.detectChanges();
  };

  it('empieza cerrado y no llama al servicio hasta abrirlo', () => {
    expect(c.abierto()).toBeFalse();
    http.expectNone(() => true);
  });

  it('al abrir saluda y ofrece preguntas sugeridas', () => {
    abrir();

    expect(c.abierto()).toBeTrue();
    expect(c.mensajes()[0].texto).toContain('asistente de Alerta Quito');
    expect(c.sugerencias().length).toBe(2);
    expect(fixture.nativeElement.querySelector('[role=dialog]')).not.toBeNull();
  });

  it('abrir de nuevo no vuelve a saludar', () => {
    abrir();
    c.alternar();
    c.alternar();

    http.expectNone(() => true);
    expect(c.mensajes().length).toBe(1);
  });

  it('envía la pregunta, muestra la respuesta y actualiza las sugerencias', () => {
    abrir();

    c.enviar('  ¿Cómo reporto?  ');
    const r = http.expectOne('/chatbot/api/chatbot/preguntar');
    expect(r.request.body).toEqual({ mensaje: '¿Cómo reporto?' });
    expect(c.pensando()).toBeTrue();
    r.flush({ respuesta: 'Entra a Reportar.', tema: 'reportar', sugerencias: ['¿Es obligatoria la foto?'], emergencia: false });

    expect(c.pensando()).toBeFalse();
    expect(c.mensajes().map((m) => m.de)).toEqual(['asistente', 'persona', 'asistente']);
    expect(c.sugerencias()).toEqual(['¿Es obligatoria la foto?']);
  });

  it('no envía mensajes vacíos ni mientras espera una respuesta', () => {
    abrir();

    c.enviar('   ');
    http.expectNone('/chatbot/api/chatbot/preguntar');

    c.enviar('hola');
    http.expectOne('/chatbot/api/chatbot/preguntar');
    c.enviar('otra');
    http.expectNone('/chatbot/api/chatbot/preguntar');
  });

  it('si es una emergencia muestra el botón para llamar al 911', () => {
    abrir();
    c.enviar('me estan asaltando');
    http.expectOne('/chatbot/api/chatbot/preguntar').flush({ respuesta: 'Llama al 911.', tema: 'emergencia', sugerencias: [], emergencia: true });
    fixture.detectChanges();

    const enlace: HTMLAnchorElement | null = fixture.nativeElement.querySelector('a[href="tel:911"]');
    expect(enlace).not.toBeNull();
  });

  it('si el servicio no responde avisa y recuerda el 911, sin romper nada', () => {
    abrir();
    c.enviar('hola');
    http.expectOne('/chatbot/api/chatbot/preguntar').flush('error', { status: 503, statusText: 'No disponible' });
    fixture.detectChanges();

    const ultimo = c.mensajes()[c.mensajes().length - 1];
    expect(ultimo.texto).toContain('no está disponible');
    expect(ultimo.emergencia).toBeTrue();
    expect(c.pensando()).toBeFalse();
  });

  it('si falla el saludo se puede reintentar al volver a abrir', () => {
    c.alternar();
    http.expectOne('/chatbot/api/chatbot/inicio').flush('error', { status: 503, statusText: 'No disponible' });
    c.alternar();
    c.alternar();

    http.expectOne('/chatbot/api/chatbot/inicio').flush(INICIO);
  });

  it('Escape cierra el panel', () => {
    abrir();

    c.cerrarConEscape();

    expect(c.abierto()).toBeFalse();
  });

  it('el campo de texto limita a 500 caracteres', () => {
    expect(c.max).toBe(500);
  });
});
