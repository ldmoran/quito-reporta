"""API del asistente de Alerta Quito (microservicio 4, en Python).

Sin base de datos y sin estado: no guarda lo que escribe la persona ni lo registra en el log.
Se publica detras del mismo nginx que la interfaz, bajo /chatbot/.
"""
from fastapi import FastAPI
from pydantic import BaseModel, Field, field_validator

from . import asistente
from .conocimiento import TEMAS

app = FastAPI(title="Alerta Quito - Asistente", version="1.0.0", docs_url=None, redoc_url=None)


class Pregunta(BaseModel):
    mensaje: str = Field(min_length=1, max_length=500)

    @field_validator("mensaje")
    @classmethod
    def no_vacio(cls, valor: str) -> str:
        valor = valor.strip()
        if not valor:
            raise ValueError("El mensaje no puede estar vacío.")
        return valor


class RespuestaApi(BaseModel):
    respuesta: str
    tema: str | None
    sugerencias: list[str]
    emergencia: bool


class TemaApi(BaseModel):
    id: str
    titulo: str
    pregunta: str


@app.get("/salud")
def salud() -> dict[str, str]:
    return {"estado": "ok", "servicio": "alerta-quito-asistente"}


@app.get("/api/chatbot/inicio", response_model=RespuestaApi)
def inicio() -> RespuestaApi:
    """Saludo y primeras preguntas sugeridas, para abrir el asistente."""
    return RespuestaApi(
        respuesta="Hola, soy el asistente de Alerta Quito. Puedo explicarte cómo reportar, qué hacer en una emergencia y "
        "cómo seguir tu reporte. ¿Qué necesitas?",
        tema=None,
        sugerencias=asistente.preguntas_iniciales(),
        emergencia=False,
    )


@app.get("/api/chatbot/temas", response_model=list[TemaApi])
def temas() -> list[TemaApi]:
    return [TemaApi(id=t.id, titulo=t.titulo, pregunta=t.pregunta) for t in TEMAS]


@app.post("/api/chatbot/preguntar", response_model=RespuestaApi)
def preguntar(datos: Pregunta) -> RespuestaApi:
    r = asistente.responder(datos.mensaje)
    return RespuestaApi(respuesta=r.respuesta, tema=r.tema, sugerencias=r.sugerencias, emergencia=r.emergencia)
