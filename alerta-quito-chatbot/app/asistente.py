"""Logica del asistente: normaliza el mensaje, busca el tema que mejor coincide y arma la respuesta."""
import re
import unicodedata
from dataclasses import dataclass

from .conocimiento import MENSAJE_911, NO_ENTENDIDO, SENALES_DE_EMERGENCIA, TEMAS, Tema

UMBRAL = 3
MAX_SUGERENCIAS = 3
# Preguntas con las que se arranca o se responde cuando no se entendio.
INICIALES = ("reportar", "emergencia", "foto", "estados")


@dataclass(frozen=True)
class Respuesta:
    respuesta: str
    tema: str | None
    sugerencias: list[str]
    emergencia: bool


def normalizar(texto: str) -> str:
    """Minusculas, sin tildes ni signos, con espacios simples: 'Contraseña?' -> 'contrasena'."""
    sin_tildes = unicodedata.normalize("NFD", texto.lower())
    sin_tildes = "".join(c for c in sin_tildes if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9 ]+", " ", sin_tildes).strip()


def _coincide(clave: str, texto: str, palabras: list[str]) -> bool:
    if " " in clave:
        return f" {clave}" in f" {texto}"
    if len(clave) <= 3:
        return clave in palabras
    return any(p.startswith(clave) for p in palabras)


def puntaje(tema: Tema, texto: str, palabras: list[str]) -> int:
    return sum(peso for clave, peso in tema.palabras.items() if _coincide(clave, texto, palabras))


def hay_emergencia(texto: str) -> bool:
    return any(normalizar(s) in texto for s in SENALES_DE_EMERGENCIA)


def _pregunta(tema_id: str) -> str:
    return next(t.pregunta for t in TEMAS if t.id == tema_id)


def preguntas_iniciales() -> list[str]:
    return [_pregunta(i) for i in INICIALES]


def responder(mensaje: str) -> Respuesta:
    texto = normalizar(mensaje)
    palabras = texto.split()
    puntajes = sorted(((puntaje(t, texto, palabras), i, t) for i, t in enumerate(TEMAS)), key=lambda x: (-x[0], x[1]))
    mejor_puntaje, _, mejor = puntajes[0]
    emergencia = hay_emergencia(texto)

    if mejor_puntaje >= UMBRAL:
        cuerpo = mejor.respuesta
        tema_id: str | None = mejor.id
        relacionadas = [t.pregunta for p, _, t in puntajes[1:] if p > 0][:MAX_SUGERENCIAS]
        if not relacionadas:
            relacionadas = [q for q in preguntas_iniciales() if q != mejor.pregunta][:MAX_SUGERENCIAS]
    else:
        cuerpo = NO_ENTENDIDO
        tema_id = None
        relacionadas = preguntas_iniciales()[:MAX_SUGERENCIAS + 1]

    if emergencia:
        # Lo primero siempre es el 911; luego, si se entendio el tema, la explicacion.
        cuerpo = MENSAJE_911 if tema_id in (None, "emergencia") else f"{MENSAJE_911}\n\n{cuerpo}"
        if tema_id is None:
            tema_id = "emergencia"
    return Respuesta(respuesta=cuerpo, tema=tema_id, sugerencias=relacionadas, emergencia=emergencia)
