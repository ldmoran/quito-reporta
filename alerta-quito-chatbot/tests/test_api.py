import logging

from fastapi.testclient import TestClient

from app.main import app

cliente = TestClient(app)


def test_salud():
    r = cliente.get("/salud")
    assert r.status_code == 200
    assert r.json()["estado"] == "ok"


def test_inicio_da_el_saludo_y_preguntas_sugeridas():
    r = cliente.get("/api/chatbot/inicio")
    assert r.status_code == 200
    assert "asistente de Alerta Quito" in r.json()["respuesta"]
    assert len(r.json()["sugerencias"]) >= 3


def test_temas_lista_todo_lo_que_sabe():
    r = cliente.get("/api/chatbot/temas")
    assert r.status_code == 200
    assert len(r.json()) >= 15
    assert {"id", "titulo", "pregunta"} <= set(r.json()[0])


def test_preguntar_responde_con_tema_y_sugerencias():
    r = cliente.post("/api/chatbot/preguntar", json={"mensaje": "¿Cómo reporto un incidente?"})
    assert r.status_code == 200
    cuerpo = r.json()
    assert cuerpo["tema"] == "reportar"
    assert cuerpo["emergencia"] is False
    assert cuerpo["sugerencias"]


def test_preguntar_ante_peligro_marca_emergencia():
    r = cliente.post("/api/chatbot/preguntar", json={"mensaje": "me estan asaltando"})
    assert r.status_code == 200
    assert r.json()["emergencia"] is True
    assert "911" in r.json()["respuesta"]


def test_rechaza_mensajes_vacios_o_demasiado_largos():
    assert cliente.post("/api/chatbot/preguntar", json={"mensaje": ""}).status_code == 422
    assert cliente.post("/api/chatbot/preguntar", json={"mensaje": "    "}).status_code == 422
    assert cliente.post("/api/chatbot/preguntar", json={"mensaje": "a" * 501}).status_code == 422
    assert cliente.post("/api/chatbot/preguntar", json={}).status_code == 422
    assert cliente.post("/api/chatbot/preguntar", json={"mensaje": 5}).status_code == 422


def test_acepta_exactamente_500_caracteres():
    assert cliente.post("/api/chatbot/preguntar", json={"mensaje": "a" * 500}).status_code == 200


def test_no_deja_lo_que_escribe_la_persona_en_el_log(caplog):
    with caplog.at_level(logging.DEBUG):
        cliente.post("/api/chatbot/preguntar", json={"mensaje": "mi secreto 1712345678 es privado"})
    assert "1712345678" not in caplog.text


def test_no_expone_la_documentacion_interactiva():
    assert cliente.get("/docs").status_code == 404
    assert cliente.get("/openapi.json").status_code in (404, 200)  # el esquema puede existir; la UI no
