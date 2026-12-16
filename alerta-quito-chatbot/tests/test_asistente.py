import pytest

from app import asistente
from app.conocimiento import TEMAS


def tema(id_: str):
    return next(t for t in TEMAS if t.id == id_)


def test_normalizar_quita_tildes_mayusculas_y_signos():
    assert asistente.normalizar("¿Cómo CREO mi Contraseña?") == "como creo mi contrasena"
    assert asistente.normalizar("  Av. 10 de Agosto!! ") == "av  10 de agosto"


@pytest.mark.parametrize("t", TEMAS, ids=lambda t: t.id)
def test_cada_pregunta_sugerida_lleva_a_su_propio_tema(t):
    r = asistente.responder(t.pregunta)
    assert r.tema == t.id, f"'{t.pregunta}' respondio '{r.tema}'"
    assert r.respuesta


@pytest.mark.parametrize(
    "mensaje, esperado",
    [
        ("no me llega el codigo al correo", "cuenta"),
        ("COMO HAGO UN REPORTE", "reportar"),
        ("la foto es obligatoria?", "foto"),
        ("no se mi contraseña", "clave_olvidada"),
        ("mi usuario esta bloqueado", "bloqueo"),
        ("nadie responde mi reporte, ya pasaron dias", "sin_respuesta"),
        ("puedo hablar en vez de escribir? el microfono", "voz"),
        ("y si otra persona ya reporto lo mismo cerca", "duplicados"),
        ("quien puede ver mi ubicacion y mis datos", "privacidad"),
        ("como uso mi ubicacion actual en el mapa", "ubicacion"),
        ("que significa en revision", "estados"),
        ("soy funcionario, como resuelvo un reporte desde la bandeja", "funcionario"),
        ("me sale demasiadas solicitudes", "limite"),
    ],
)
def test_entiende_formas_distintas_de_preguntar(mensaje, esperado):
    assert asistente.responder(mensaje).tema == esperado


def test_si_no_entiende_lo_dice_y_ofrece_preguntas():
    r = asistente.responder("quiero comprar una pizza grande de queso")
    assert r.tema is None
    assert "No estoy seguro" in r.respuesta
    assert len(r.sugerencias) >= 3
    assert not r.emergencia


@pytest.mark.parametrize(
    "mensaje",
    ["me estan asaltando ayuda", "hay un incendio en mi calle", "ESTOY HERIDO", "auxilio por favor", "hay heridos en el choque"],
)
def test_ante_peligro_inmediato_lo_primero_es_el_911(mensaje):
    r = asistente.responder(mensaje)
    assert r.emergencia is True
    assert r.respuesta.startswith("Si estás en peligro ahora, llama al 911")
    assert r.tema is not None


def test_una_pregunta_normal_no_se_marca_como_emergencia():
    assert asistente.responder("como reporto un bache").emergencia is False
    assert asistente.responder("que hago si es una emergencia").emergencia is False


def test_emergencia_con_tema_conocido_agrega_la_explicacion_despues_del_911():
    r = asistente.responder("me robaron y quiero reportar con foto")
    assert r.emergencia is True
    assert r.respuesta.startswith("Si estás en peligro ahora")
    assert "foto" in r.respuesta.lower()


def test_las_sugerencias_no_repiten_la_pregunta_respondida():
    for t in TEMAS:
        r = asistente.responder(t.pregunta)
        assert t.pregunta not in r.sugerencias
        assert len(r.sugerencias) <= 4


def test_las_palabras_cortas_solo_coinciden_exactas():
    # 've' o 'mis' no deben activar temas por ser inicio de otras palabras como 'verificar' o 'misterio'
    assert asistente.responder("misterio ventana verano").tema is None


def test_respuestas_coinciden_con_las_reglas_reales_del_sistema():
    """Si cambia una regla en el servicio, esta prueba obliga a actualizar lo que dice el asistente."""
    assert "30 minutos en emergencias, 48 horas" in tema("sin_respuesta").respuesta      # SeguimientoReporte
    assert "6 dígitos" in tema("cuenta").respuesta and "10 minutos" in tema("cuenta").respuesta
    assert "5 intentos" in tema("cuenta").respuesta                                   # VerificacionCuentaService
    assert "30 minutos" in tema("clave_olvidada").respuesta                           # RecuperacionPasswordService
    assert "3 intentos" in tema("bloqueo").respuesta                                  # AuthServiceImpl.MAX_INTENTOS
    assert "5 MB" in tema("foto").respuesta and "500 caracteres" in tema("voz").respuesta
    assert "165 metros" in tema("duplicados").respuesta and "48 horas" in tema("duplicados").respuesta
    assert "911" in tema("emergencia").respuesta
    assert "simuladas" in tema("simulado").respuesta


def test_cada_tema_tiene_datos_completos_y_ids_unicos():
    ids = [t.id for t in TEMAS]
    assert len(ids) == len(set(ids))
    for t in TEMAS:
        assert t.titulo and t.pregunta and t.respuesta and t.palabras
