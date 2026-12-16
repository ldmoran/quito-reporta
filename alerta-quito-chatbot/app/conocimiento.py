"""Base de conocimiento del asistente de Alerta Quito.

Cada tema tiene una pregunta tipica, la respuesta y palabras clave (raices) con las que se reconoce.
No hay inteligencia artificial de pago ni se guarda nada de lo que escribe la persona: es un buscador
por reglas, rapido y predecible. Lo que responde debe coincidir con lo que hace el sistema; si el
sistema cambia, se actualiza aqui y en sus pruebas.
"""
from dataclasses import dataclass, field


@dataclass(frozen=True)
class Tema:
    id: str
    titulo: str
    pregunta: str
    respuesta: str
    # raiz -> peso. Una palabra del mensaje coincide si empieza con la raiz.
    palabras: dict[str, int] = field(default_factory=dict)


TEMAS: tuple[Tema, ...] = (
    Tema(
        id="reportar",
        titulo="Cómo reportar un incidente",
        pregunta="¿Cómo reporto un incidente?",
        respuesta=(
            "Entra a «Reportar un incidente» y sigue 3 pasos cortos: 1) elige qué está pasando, 2) marca dónde ocurrió "
            "(con el mapa, escribiendo la dirección o con «Usar mi ubicación actual») y 3) adjunta una foto y, si quieres, "
            "un detalle. Al enviarlo verás el código de tu reporte."
        ),
        palabras={"report": 3, "incident": 2, "enviar": 2, "crear": 2, "nuevo": 1, "como": 1, "paso": 1, "denunci": 2},
    ),
    Tema(
        id="emergencia",
        titulo="Emergencias y el 911",
        pregunta="¿Qué hago si es una emergencia?",
        respuesta=(
            "Si hay peligro inmediato, llama al 911. Alerta Quito no reemplaza una llamada de emergencia. En los tipos marcados "
            "como «Emergencia» (por ejemplo, accidente de tránsito o robo o asalto) la foto es opcional para no retrasarte, "
            "y hay un botón «Llamar al 911» que abre el teléfono con el número ya escrito (no marca solo). Esos reportes "
            "aparecen primero en la bandeja de la entidad."
        ),
        palabras={"emergenc": 4, "911": 4, "urgent": 3, "peligro": 3, "ayuda": 1, "llamar": 2, "telefon": 1, "inmediat": 2},
    ),
    Tema(
        id="foto",
        titulo="La foto del reporte",
        pregunta="¿Es obligatoria la foto?",
        respuesta=(
            "Sí, la foto es obligatoria (JPG, PNG o WEBP, de hasta 5 MB), salvo en las emergencias, donde puedes enviar el reporte "
            "sin foto y adjuntarla después desde el detalle de tu reporte (solo una vez). Quitamos de la foto los datos ocultos, "
            "como el GPS de la cámara; el lugar queda solo en el reporte."
        ),
        palabras={"foto": 4, "imagen": 3, "fotograf": 3, "adjunt": 2, "camara": 2, "obligatori": 2, "tamano": 1, "peso": 1},
    ),
    Tema(
        id="ubicacion",
        titulo="La ubicación",
        pregunta="¿Cómo indico dónde ocurrió?",
        respuesta=(
            "En el paso 2 puedes tocar «Usar mi ubicación actual», buscar una dirección (por ejemplo «Av. 10 de Agosto y Colón») "
            "o tocar el mapa. La ubicación debe estar dentro de Quito. Puedes agregar una referencia, como «frente al parque»."
        ),
        palabras={"ubicacion": 4, "donde": 3, "mapa": 3, "direccion": 3, "lugar": 2, "calle": 2, "gps": 2, "referencia": 2},
    ),
    Tema(
        id="estados",
        titulo="Estados del reporte",
        pregunta="¿Qué significa cada estado de mi reporte?",
        respuesta=(
            "Registrado: llegó y nadie lo ha tomado. En revisión: un funcionario lo está revisando. En atención: se está "
            "atendiendo. Resuelto: se cerró con una foto de la solución. Rechazado: no procede y el funcionario escribe el "
            "motivo. Puedes ver el estado en «Mis reportes», que se actualiza solo."
        ),
        palabras={"estado": 4, "significa": 2, "registrad": 2, "revision": 2, "atencion": 2, "resuelt": 2, "rechazad": 2, "seguimient": 2, "mis": 1},
    ),
    Tema(
        id="sin_respuesta",
        titulo="Reportes sin respuesta",
        pregunta="Mi reporte no tiene respuesta, ¿qué hago?",
        respuesta=(
            "Si un reporte sigue «Registrado» pasado el plazo (30 minutos en emergencias, 48 horas en los demás), se marca como "
            "«Sin respuesta». La atención de las entidades no está garantizada. Si es urgente, llama al 911."
        ),
        palabras={"respuesta": 4, "respond": 4, "nadie": 2, "demora": 3, "tarda": 3, "esper": 2, "pasa": 1, "garantiz": 2, "ignor": 2},
    ),
    Tema(
        id="simulado",
        titulo="La atención es simulada",
        pregunta="¿Cómo se atiende mi reporte de verdad?",
        respuesta=(
            "En este sistema la derivación a las entidades y su atención son simuladas: el reporte se registra y se asigna a la "
            "entidad responsable, pero no se despachan equipos reales. Para una emergencia real, llama al 911."
        ),
        palabras={"simulad": 4, "real": 2, "derivacion": 3, "deriva": 2, "entidad": 2, "despach": 3, "verdad": 3, "atiende": 3},
    ),
    Tema(
        id="duplicados",
        titulo="Reportes repetidos",
        pregunta="¿Y si ya reportaron lo mismo?",
        respuesta=(
            "Antes de enviar, el sistema te avisa si ya hay reportes abiertos del mismo tipo a menos de unos 165 metros en las "
            "últimas 48 horas. No bloquea nada: si es el mismo incidente no hace falta enviar otro; si es distinto, continúa."
        ),
        palabras={"duplic": 4, "repetid": 3, "mismo": 2, "ya report": 2, "cerca": 2, "otro": 1, "igual": 1},
    ),
    Tema(
        id="cuenta",
        titulo="Crear y verificar mi cuenta",
        pregunta="¿Cómo creo y verifico mi cuenta?",
        respuesta=(
            "En «Crear cuenta de ciudadano» escribe tu nombre, cédula, correo, usuario y contraseña. Te enviamos un código de 6 "
            "dígitos al correo; escríbelo en la pantalla de verificación. Vence en 10 minutos y tienes 5 intentos; si no llega, "
            "pide otro código (espera 1 minuto) y revisa la carpeta de no deseados."
        ),
        palabras={"cuenta": 3, "registr": 3, "verific": 4, "codigo": 4, "correo": 3, "crear": 2, "llega": 2, "activar": 2},
    ),
    Tema(
        id="clave_olvidada",
        titulo="Olvidé mi contraseña",
        pregunta="Olvidé mi contraseña, ¿qué hago?",
        respuesta=(
            "En el inicio de sesión pulsa «¿Olvidó su contraseña?», escribe tu usuario o correo y te llegará un enlace que vence en "
            "30 minutos y sirve una sola vez. Con él eliges una contraseña nueva. Si no puedes, pide al administrador que la restablezca."
        ),
        palabras={"olvid": 4, "contrasen": 3, "clave": 3, "recuper": 3, "restablec": 3, "cambiar": 2, "enlace": 2},
    ),
    Tema(
        id="bloqueo",
        titulo="Cuenta bloqueada",
        pregunta="Mi cuenta está bloqueada",
        respuesta=(
            "La cuenta se bloquea tras 3 intentos fallidos de ingreso. La desbloquea el administrador, o puedes recuperar el acceso "
            "con el enlace de «¿Olvidó su contraseña?», que también la desbloquea."
        ),
        palabras={"bloque": 4, "intentos": 3, "desbloque": 4, "entrar": 1, "ingres": 1, "acceso": 1},
    ),
    Tema(
        id="privacidad",
        titulo="Privacidad de mis datos",
        pregunta="¿Quién ve mis datos y mi ubicación?",
        respuesta=(
            "Tu reporte y su ubicación solo los ven tú, el funcionario de la entidad responsable y el administrador. Las fotos se "
            "guardan sin los datos ocultos de la cámara (como el GPS). Este asistente no guarda lo que escribes."
        ),
        palabras={"privacid": 4, "datos": 3, "ve": 1, "quien": 2, "seguro": 2, "segurid": 3, "personal": 2, "confidencial": 3},
    ),
    Tema(
        id="voz",
        titulo="Dictar por voz",
        pregunta="¿Puedo dictar el detalle por voz?",
        respuesta=(
            "Sí. En el paso 3 pulsa el micrófono, cuenta qué pasa y el texto se escribe solo (hasta 500 caracteres). Funciona en "
            "Chrome y Edge; pide permiso para usar el micrófono."
        ),
        palabras={"voz": 4, "dictar": 4, "dicta": 3, "microfon": 4, "hablar": 3, "audio": 2},
    ),
    Tema(
        id="funcionario",
        titulo="Soy funcionario",
        pregunta="¿Cómo atiendo un reporte?",
        respuesta=(
            "En la bandeja ves los reportes de tu entidad, con las emergencias primero y filtros para emergencias y sin respuesta. "
            "Abre uno y usa «Atender reporte»: elige el nuevo estado. Para resolver debes subir la foto de la solución; para "
            "rechazar debes escribir el motivo (es definitivo)."
        ),
        palabras={"funcionari": 4, "bandeja": 4, "atender": 3, "atiendo": 5, "resolver": 3, "rechazar": 3, "entidad": 1, "cerrar": 2},
    ),
    Tema(
        id="administrador",
        titulo="Soy administrador",
        pregunta="¿Qué puede hacer el administrador?",
        respuesta=(
            "Gestiona entidades, tipos de incidente, funcionarios y usuarios (desbloquear cuentas y restablecer claves), consulta "
            "las estadísticas, incluidos los reportes sin respuesta, y revisa la auditoría de cambios."
        ),
        palabras={"administrad": 4, "admin": 3, "estadistic": 3, "auditori": 3, "mantenimient": 3, "usuarios": 2, "tipos": 1},
    ),
    Tema(
        id="limite",
        titulo="«Demasiadas solicitudes»",
        pregunta="Me dice «demasiadas solicitudes»",
        respuesta=(
            "El sistema limita cuántas acciones seguidas se pueden hacer para evitar abusos. Espera unos segundos (el mensaje dice "
            "cuántos) e intenta de nuevo."
        ),
        palabras={"demasiad": 4, "solicitud": 3, "limite": 3, "muchas": 2, "429": 3, "espere": 2},
    ),
)

# Palabras que indican un peligro inmediato: se responde primero con el 911.
SENALES_DE_EMERGENCIA: tuple[str, ...] = (
    "me asaltan", "me estan asaltando", "me robaron", "estoy herid", "hay heridos", "hay un herido", "incendio", "fuego",
    "me siguen", "me persiguen", "balacera", "disparos", "secuestr", "agresion", "violencia", "me estan golpeando",
    "no respira", "inconsciente", "choque grave", "ayuda urgente", "auxilio", "socorro",
)

MENSAJE_911 = (
    "Si estás en peligro ahora, llama al 911 de inmediato. Este asistente y los reportes de Alerta Quito no reemplazan una "
    "llamada de emergencia."
)

NO_ENTENDIDO = (
    "No estoy seguro de haber entendido. Puedo ayudarte con cómo reportar, emergencias y el 911, la foto, la ubicación, los "
    "estados de tu reporte, tu cuenta y tu contraseña. Prueba con una de estas preguntas."
)
