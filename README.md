# Alerta Quito

Sistema de reporte de incidentes viales y de seguridad en Quito. El ciudadano reporta con **tipo, foto y ubicación**
(sin llamar por teléfono); el sistema lo **deriva automáticamente** a la entidad competente (EPMMOP, AMT, EEQ, Policía,
Bomberos), prioriza las emergencias y deja al ciudadano **seguir el estado** de su reporte hasta que se resuelve con
evidencia.

Proyecto de Construcción y Evolución de Software (ESPE, NRC 36846) · *Propuesta SI*.

## Estructura

```
AlertaQuito/
├── servicios/                Maven multi-módulo · Spring Boot 3 · Java 21 · JPA · JWT   (3 microservicios Java)
│   ├── comun/                  errores, seguridad JWT y límite de solicitudes que comparten los tres
│   ├── modelo-negocio/         entidades y repositorios de la base de negocio (los usan catálogo y reportes)
│   ├── identidad/              microservicio 1: cuentas, login, verificación, recuperación de clave
│   ├── catalogo/               microservicio 2: tipos de incidente y entidades, y su mantenimiento
│   └── reportes/               microservicio 3: reportes, bandeja, fotos, funcionarios, estadísticas, auditoría
├── alerta-quito-chatbot/     FastAPI · Python 3.12                                   (microservicio 4: asistente de ayuda)
├── alerta-quito-interfaz/    Angular 19 · Leaflet                                    (pantallas)
├── base-de-datos/
│   ├── reset_seguridad.sql   BD de seguridad: usuarios, perfiles, intentos de acceso (el "login")
│   └── reset_bd.sql          BD de negocio: reportes, entidades, tipos de incidente, funcionarios
├── scripts/
│   ├── prueba_humo.py        Recorre el flujo completo contra el sistema levantado
│   └── reiniciar_bases.py    Borra y recarga las dos bases con los datos iniciales
├── docker-compose.yml        Todo el sistema local con un comando
├── .env.example              Plantilla para activar un correo real (copiar como .env)
├── render.yaml               Despliegue en Render (comentado: 3er parcial)
└── .github/workflows/ci.yml  Pipeline: pruebas + build + sistema completo
```

### Arquitectura: 4 microservicios, 2 lenguajes, 2 bases PostgreSQL

```
                       navegador ──► nginx (interfaz Angular, mismo origen, sin CORS)
                                       │ reparte por ruta
          ┌──────────────┬─────────────┼──────────────┬───────────────────┐
   /api/auth/**   /api/tipos-incidente  /api/** (el resto)           /chatbot/**
   /api/admin/usuarios**  /api/entidades                                  │
          │      /api/admin/mantenimiento/**      │                       │
     IDENTIDAD         CATALOGO              REPORTES                ASISTENTE
     (Java)            (Java)                (Java)                  (Python)
          │                │                    │  ▲                      │
          │                └─────┬──────────────┘  │ HTTP con el token    sin base
   BD seguridad            BD negocio              │ del administrador
 alerta_quito_seguridad    alerta_quito ◄──────────┘ (cuentas de funcionarios, auditoría)
```

| Servicio | Lenguaje | Base | Qué hace |
|---|---|---|---|
| **identidad** | Java | `alerta_quito_seguridad` | cuentas, login (emite el JWT), registro con código por correo, olvidé mi clave, bloqueo, buscador y desbloqueo de usuarios |
| **catalogo** | Java | `alerta_quito` | tipos de incidente y entidades que atienden, y su mantenimiento por el administrador |
| **reportes** | Java | `alerta_quito` | reportes, bandeja, fotos, funcionarios designados a cada entidad, estadísticas, auditoría |
| **asistente** | Python | ninguna | responde preguntas frecuentes por reglas, sin IA de pago y sin guardar lo que se escribe |

Cómo se llevan entre sí:

* **El token lo firma solo identidad.** Catálogo y reportes únicamente lo *verifican* con el mismo secreto (`JWT_SECRETO`); no
  consultan a identidad en cada solicitud. El token trae usuario, nombre, correo y perfiles.
* **La ficha del ciudadano** (tabla `usuario` de negocio) ya no la crea el login: reportes la crea sola la primera vez que la
  persona llega con su token.
* **Reportes y catálogo comparten la base de negocio** a propósito: los triggers de la base derivan cada reporte según el
  catálogo de tipos y entidades, y eso exige que estén en la misma base. Identidad nunca la toca.
* **Cuando el administrador crea o edita un funcionario**, reportes le pide la cuenta a identidad por HTTP
  (`/api/interno/cuentas`, reenviando el token del administrador, que identidad vuelve a validar) y guarda la designación a una
  entidad. Son dos servicios sin transacción común: si falla la designación, reportes deshace la cuenta (compensación). Si
  identidad no responde, el administrador recibe un aviso claro (503).
* **La auditoría** junta la base de negocio (reportes) con la de seguridad (identidad, `/api/interno/auditoria`). Si identidad
  no responde, avisa en lugar de mostrarse incompleta como si estuviera completa.
* `/api/interno/**` es solo entre servicios: el proxy web responde 404 y no sale hacia el navegador.

Cada servicio Java sigue el mismo diseño en capas que el SGFDM: `controller` (REST) → `service` → `repository` → `entity`, con
`dto`, `config`, `auth` y `exception`. Se compilan y prueban juntos con `mvn verify` dentro de `servicios/`, y se empaquetan con
**un solo Dockerfile** (`--build-arg SERVICIO=identidad|catalogo|reportes`).

| Base | Script | Qué guarda |
|---|---|---|
| `alerta_quito_seguridad` | `reset_seguridad.sql` | usuarios, contraseñas (bcrypt), perfiles/roles, bloqueos, bitácora de ingresos |
| `alerta_quito` | `reset_bd.sql` | ficha del usuario, entidades, funcionarios, tipos de incidente, reportes, ubicación, derivación, historial de estados, evidencias |

El login funciona como en el SGFDM: `CustomAuthenticationProvider` → `AuthService` valida contra la base de seguridad y
cada perfil (`CIUDAD`, `FUNCIO`, `ADMINI`) se convierte en `ROLE_<código>`.

## Cómo correrlo

### Comandos del día a día

Todos se ejecutan **parados en la carpeta del proyecto** (donde están `docker-compose.yml` e `iniciar.bat`):
`C:\Users\User\OneDrive\Desktop\8VO SEMESTRE\const_evo\Proyecto\AlertaQuito`.
Para abrir una consola ahí: en el Explorador de archivos entre a esa carpeta, escriba `cmd` o `powershell` en la barra de
direcciones y pulse Enter.

| Quiero... | Doble clic en... | O por consola |
|---|---|---|
| **Encender** el sistema (abre Docker Desktop si hace falta y el navegador) | `iniciar.bat` | `docker compose up -d --build --wait` |
| **Apagarlo** conservando los datos | `detener.bat` | `docker compose stop` |
| **Borrar los datos** y dejar las bases como nuevas | `reiniciar-bases.bat` | `python scripts/reiniciar_bases.py` |
| Ver si todo funciona de punta a punta | | `python scripts/prueba_humo.py` |
| Ver los mensajes de un servicio (si algo falla) | | `docker compose logs identidad` (o `catalogo`, `reportes`, `chatbot`) |
| Ver qué está corriendo | | `docker compose ps` |
| Apagar **y borrar** contenedores y discos | | `docker compose down -v` |

La primera vez `iniciar.bat` tarda varios minutos (compila todo); las siguientes son rápidas. Docker Desktop debe estar
instalado. Cuando termina, la aplicación queda en http://localhost:4200.


### Opción A — Docker (recomendada)

```bash
docker compose up --build
```

| | URL |
|---|---|
| Interfaz | http://localhost:4200 |
| API (salud) | http://localhost:8080/actuator/health |
| Correos de prueba (Mailpit) | http://localhost:8025 |
| BD negocio (DBeaver) | `localhost:5432` · `alerta_quito` · `postgres`/`postgres` |
| BD seguridad (DBeaver) | `localhost:5433` · `alerta_quito_seguridad` · `postgres`/`postgres` |

Para verificar que todo funciona: `python scripts/prueba_humo.py`.

### Conectarse con DBeaver

*Nueva conexión → PostgreSQL* y use estos datos (con `docker compose up` corriendo):

| | Base de **negocio** | Base de **seguridad** |
|---|---|---|
| Host | `localhost` | `localhost` |
| Puerto | `5432` | `5433` |
| Base de datos | `alerta_quito` | `alerta_quito_seguridad` |
| Usuario / clave | `postgres` / `postgres` | `postgres` / `postgres` |

(Credenciales de desarrollo, solo accesibles desde su computador.) Las tablas están en *Schemas → public → Tables*.

### Reiniciar las bases cuando haga falta

| Quiero... | Comando |
|---|---|
| Dejar las dos bases como nuevas (usuarios, reportes y auditoría se pierden; los contenedores siguen) | `python scripts/reiniciar_bases.py` |
| Lo mismo desde DBeaver | abrir `base-de-datos/reset_bd.sql` (en la base `alerta_quito`) y `reset_seguridad.sql` (en `alerta_quito_seguridad`) y ejecutar el script completo (Alt+X) |
| Recrear también los contenedores y sus discos | `docker compose down -v` y luego `docker compose up -d --build` |

Cada `reset_*.sql` empieza borrando todo (`DROP`), así que se puede ejecutar las veces que haga falta. Tras reiniciar,
cierre la sesión (*Salir*) del navegador: los usuarios se volvieron a crear.

### Opción B — sin Docker para el código

1. Dos bases Postgres (por ejemplo las de `docker compose up db-seguridad db-negocio`) o crearlas a mano y ejecutar
   en DBeaver `reset_seguridad.sql` y `reset_bd.sql` (Execute script · Alt+X) cada una en su base.
2. Los tres servicios Java, cada uno en su consola, desde `servicios/` (identidad y catálogo necesitan sus puertos distintos):
   `mvn -pl identidad -am spring-boot:run -Dspring-boot.run.jvmArguments="-Dserver.port=8081"`,
   `mvn -pl catalogo -am spring-boot:run -Dspring-boot.run.jvmArguments="-Dserver.port=8082"` y
   `mvn -pl reportes -am spring-boot:run -Dspring-boot.run.jvmArguments="-Dserver.port=8080 -Dapp.identidad.url=http://localhost:8081"`.
3. Interfaz: `cd alerta-quito-interfaz && npm install && npm start` (el proxy reparte `/api` entre 8081, 8082 y 8080, y `/chatbot` al 8001).

## Diseño y marca

Las ventanas emergentes (formularios de alta y edición, confirmaciones, avisos y el detalle de auditoría) usan **SweetAlert2**
(`core/alertas.service.ts`) en lugar de los cuadros del navegador.

La interfaz sigue el lenguaje visual del SGFDM: Bootstrap 5, íconos Font Awesome 4.7, fuente Cabin, cabecera azul,
menú lateral blanco y un login con imágenes de fondo y panel curvo.

Los archivos de marca viven en `alerta-quito-interfaz/public/images/` (**no** en `dist/`, que se borra al compilar) y sus
nombres se configuran en `alerta-quito-interfaz/src/app/core/marca.ts`:

| Archivo | Uso |
|---|---|
| `imagen1.jpg` … `imagen5.jpg` | Fotos que rotan de fondo en el login y el registro. **Las que no existan se omiten solas.** Para cambiarlas: ponga los originales (`.png`, `.jpg` o `.webp`, 16:9 y de 1920 px de ancho o más; el sujeto hacia la derecha porque el panel del login tapa el tercio izquierdo) en `alerta-quito-interfaz/fotos-originales/` con esos nombres y ejecute `python scripts/preparar_fotos.py`, que los optimiza y los deja en `public/images/`. |
| `slide1..4.svg` | Ilustraciones de respaldo: solo se usan si no existe ninguna foto |
| `logo.svg` (o `.png`) | Logo vertical del panel de acceso (fondo claro) |
| `logo_horizontal.svg` | Logo blanco de la cabecera azul |
| `favicon.svg` | Ícono de la pestaña |

El logo actual es un marcador de posición generado para el proyecto.

## Usuarios de demostración

Se crean en `reset_seguridad.sql` (**solo desarrollo**, cambiar antes de producción).

| Perfil | Usuario | Contraseña |
|---|---|---|
| Administrador | `admin` | `Admin123*` |
| Funcionario EPMMOP | `func.epmmop` | `Func123*` |
| Funcionario Policía | `func.policia` | `Func123*` |
| Ciudadano | `ciudadano.demo` | `Ciud123*` |

## Flujo de usuarios y contraseñas

**Política de contraseñas** (se valida en el API y se muestra en vivo en las pantallas de registro y cambio de clave):
entre 8 y 72 caracteres, al menos una mayúscula, una minúscula, un número y un símbolo, sin espacios y sin contener el
nombre de usuario. Aplica al autoregistro, al cambio de clave y a cualquier clave que asigne el administrador; las
temporales que genera el sistema siempre la cumplen (`PoliticaPassword`, `ClaveSegura`, `core/validadores.ts`).

* **Ciudadano:** se registra solo (`/registro`).
* **Funcionario:** lo crea el **administrador** (*Mantenimiento → Funcionarios*) indicando su entidad. El sistema genera
  una **contraseña temporal**, la envía por correo y la muestra una vez al administrador. Mientras no la cambie, el API
  solo le permite `/api/auth/cambiar-password` (debe escribir la temporal y una nueva); al cambiarla ya trabaja normal.
* **Olvidó su clave (autoservicio):** en el login, *¿Olvidó su contraseña?* → escribe su usuario o correo → recibe un
  enlace que vence en 30 minutos y sirve una sola vez → elige una clave nueva (que también desbloquea la cuenta). Del
  enlace solo se guarda el hash del token; la respuesta es igual exista o no la cuenta; máximo 3 solicitudes por hora.
* **Olvidó su clave (por el administrador):** *Restablecer clave* en Funcionarios o Usuarios → nueva temporal + cambio obligatorio.
* **Bloqueo:** 3 intentos fallidos bloquean al usuario (trigger en la base); lo desbloquea el administrador o el enlace
  de recuperación.

### Correo

El sistema envía correos con Spring Mail (claves temporales y enlaces de recuperación). Por defecto, en Docker, va a
**Mailpit** (http://localhost:8025): un buzón falso que muestra los correos *sin entregarlos a nadie*. Para que lleguen
a bandejas reales **no hace falta tener un servidor propio**: se usa el SMTP de un proveedor (Gmail con contraseña de
aplicación o Brevo, ambos gratis). Copie `.env.example` como `.env`, descomente la opción elegida, complete usuario y
clave y reinicie con `docker compose up -d`. El detalle paso a paso está dentro de `.env.example`.

Con `CORREO_HABILITADO=false` no se envía nada: el administrador ve la clave temporal en pantalla y entrega el enlace
de recuperación por otro medio.

## Asistente de ayuda (microservicio en Python)

`alerta-quito-chatbot/` es un servicio aparte (FastAPI, Python 3.12) que responde preguntas frecuentes del sistema: cómo reportar,
emergencias y el 911, la foto, la ubicación, los estados, la cuenta y la contraseña. Es el segundo lenguaje de la arquitectura de
microservicios (los otros tres van en Java).

- **Sin IA de pago, sin base de datos y sin estado:** busca por reglas en una base de conocimiento (`app/conocimiento.py`) y no
  guarda ni registra lo que escribe la persona.
- **Ante peligro inmediato** ("me están asaltando", "hay un incendio"...) responde primero con el 911 y muestra el botón de llamar.
- **API:** `GET /salud`, `GET /api/chatbot/inicio`, `GET /api/chatbot/temas`, `POST /api/chatbot/preguntar` (`{"mensaje": "..."}`, hasta 500 caracteres).
- **En la web:** botón flotante «Ayuda» en todas las pantallas internas. nginx lo publica en `/chatbot/` (variable `CHATBOT_UPSTREAM`);
  en desarrollo, `proxy.conf.json` lo envía a `localhost:8001` (en Compose se publica en 8001 para no chocar con el Moodle de pruebas).
- **Pruebas:** `cd alerta-quito-chatbot && python -m venv .venv && .venv/Scripts/pip install -r requirements-dev.txt && .venv/Scripts/python -m pytest`; para correrlo suelto: `.venv/Scripts/python -m uvicorn app.main:app --port 8001`.
  Una de las pruebas obliga a que lo que dice el asistente coincida con las reglas reales (plazos, intentos, tamaños).
- **Si cambia una regla del sistema**, hay que actualizar la respuesta del tema en `conocimiento.py` y su prueba.

## Atención a los comentarios de la docente

Las devoluciones de las entregas (propuesta, tareas 1, 2, 4 y 5) están aplicadas así:

| Comentario | Cómo se resuelve en el sistema |
|---|---|
| Verificación de cuentas | Al registrarse, la persona recibe un **código de 6 dígitos** por correo (HMAC-SHA-256 con `OTP_PEPPER`, vence en 10 min, 5 intentos, 3 envíos por hora). Hasta ingresarlo no puede iniciar sesión (`/api/auth/verificar-correo`, `/api/auth/reenviar-codigo`). Las cuentas que crea el administrador nacen verificadas. Sin correo configurado (desarrollo), la cuenta se da por verificada y queda un aviso en el log. |
| Emergencias y la foto que retrasa la ayuda | En los tipos marcados como **emergencia** la foto es **opcional**: se envía el reporte de inmediato y la foto se adjunta después (`POST /api/reportes/{id}/foto`, una sola vez, solo el dueño). El disparador `fn_reporte_exige_foto` de la base ya exceptúa las emergencias. En el flujo del ciudadano hay un botón **Llamar al 911** que abre el marcador del teléfono con el número escrito (no marca solo). |
| Reportes sin respuesta, sin presentar la atención como garantizada | Un reporte que sigue REGISTRADO pasado el plazo (**30 min** en emergencias, **48 h** en el resto) se marca **sin respuesta**: el funcionario lo ve con filtro propio en la bandeja, el administrador lo cuenta en Estadísticas y al ciudadano se le avisa que la atención no está garantizada y que, si es urgente, llame al 911. |
| Reportes duplicados | No se bloquea ni se fusiona (la detección automática sigue fuera del alcance): antes de enviar, el sistema avisa cuántos reportes **abiertos del mismo tipo** hay a menos de ~165 m en las últimas 48 h (`GET /api/reportes/cercanos`, solo cantidad y fecha, sin datos de otras personas). El funcionario puede **rechazar** un duplicado indicando el motivo. |
| Reportes falsos / límite de solicitudes (denegación de servicio) | Filtro `LimiteSolicitudesFilter`: 60 solicitudes por minuto por usuario (o por IP si no ha iniciado sesión), 5 inicios de sesión por minuto y 20 por minuto en registro/recuperación (por IP); por usuario, 5 reportes nuevos por hora. Responde `429` con `Retry-After`. Se ajusta con `LIMITE_*`. Rechazar un reporte exige motivo. |
| Reportes rechazados: falso o duplicado, y cuentas que abusan | Al rechazar, el funcionario indica el motivo escrito y si es **falso** o **duplicado** (en ese caso, el **código del reporte original**). Al **tercer reporte falso** de una misma persona, identidad **suspende su cuenta** (queda bloqueada hasta que un administrador la revise y la desbloquee) y se **avisa por correo a los administradores**; los duplicados no cuentan. La orden la da el servicio de reportes con un secreto compartido entre servicios (`TOKEN_INTERNO`), no una persona. |
| Intentos de acceso no autorizado | Todo intento de ver, atender o adjuntar algo a un reporte ajeno queda en la **auditoría** (acción *Acceso denegado*, con usuario, fecha y reporte), aunque la solicitud termine en error. |
| Metadatos de las imágenes y ubicación protegida | Al guardar cada foto se **eliminan EXIF, GPS, XMP, IPTC y comentarios** (solo se conserva la orientación para que no salga girada) y se rechaza lo que no sea una imagen real. La ubicación del incidente **se conserva aparte**, en la tabla `UBICACION`, y solo la ven el dueño del reporte, el funcionario de la entidad competente y el administrador. |
| Derivación y atención simuladas | Lo dicen la pantalla de confirmación y el detalle del reporte; no se despachan equipos reales. |

## Mantenimiento y auditoría (administrador)

Como en el SGFDM, el administrador gestiona los catálogos desde la aplicación, sin tocar la base:

| Pantalla | Qué permite |
|---|---|
| *Mantenimiento → Entidades* | Alta, edición y activar/desactivar entidades de respuesta. No se desactiva una entidad con tipos o funcionarios activos. |
| *Mantenimiento → Tipos de incidente* | Alta y edición: nombre, entidad que lo atiende, prioridad (1 a 4) y si es emergencia (siempre prioridad 1). Un tipo nuevo aparece enseguida en el formulario del ciudadano y sus reportes se derivan a la entidad elegida. A un tipo con reportes no se le cambia la entidad. |
| *Mantenimiento → Funcionarios* | Alta, **edición** (nombre, cédula, correo, cargo, entidad), baja y **nueva alta**, restablecer clave, búsqueda y filtro por estado. |
| *Usuarios* | Desbloquear cuentas y restablecer claves. |
| *Auditoría* | Últimos 100 movimientos de las dos bases con filtros por tabla, acción y usuario; *Ver cambios* muestra cada versión del registro y resalta lo que cambió. |
| *Estadísticas* | Reportes por estado y por tipo. |

Nada se borra: se activa o desactiva, para conservar el historial. Todo cambio queda en las tablas `*_hist` y `auditoria`
con el usuario real.

## Reglas que garantiza la base de datos (triggers)

| Regla del PDF | Dónde |
|---|---|
| Número de reporte `RQ-2026-000001`, prioridad según el tipo | `fn_reporte_antes_insertar` |
| Derivación automática a la entidad del tipo (bache → EPMMOP, asalto → Policía) | `fn_reporte_despues_insertar` |
| Un reporte sin foto no existe | `fn_reporte_exige_foto` (constraint trigger diferido) |
| Solo transiciones válidas; no se resuelve sin foto de resolución; un caso cerrado no se reabre | `fn_reporte_antes_actualizar` |
| Cada cambio de estado con fecha y responsable | `fn_reporte_despues_actualizar` → `historial_estado` |
| Ubicación solo dentro de Quito | `CHECK` en `ubicacion` |
| La evidencia no se edita ni se borra | `fn_evidencia_inmutable` |
| Bloqueo tras 3 intentos fallidos | `fn_usuario_bloqueo` (BD de seguridad) |
| **Mantenimiento:** historial (`*_hist`) y auditoría de entidades, tipos de incidente, funcionarios, usuarios y perfiles | `fn_*_audit` → `auditoria` |

El API envía el usuario real a los triggers con `set_config('app.usuario', …)` (equivale al `DBMS_SESSION.SET_IDENTIFIER`
del SGFDM), así la auditoría dice **quién** hizo el cambio y no solo "postgres".

## Pruebas

```bash
cd servicios && mvn verify                  # los 3 servicios: unitarias + integración (Testcontainers, requiere Docker)
cd alerta-quito-interfaz && npm test        # Karma/Jasmine (Chrome)
python scripts/prueba_humo.py               # extremo a extremo (con docker compose arriba)
```

Cada servicio tiene su prueba de integración (`IdentidadIT`, `CatalogoIT`, `ReportesIT`): levantan **Postgres reales** y les
cargan los mismos `reset_*.sql`, de modo que los triggers se prueban de verdad (en `ReportesIT` identidad se simula con un
servidor HTTP mínimo; lo que cruza servicios de verdad lo cubre `prueba_humo.py`). Entre todas cubren: bache solo a la EPMMOP, asalto con prioridad máxima, resolver sin foto, reporte
fuera de Quito, bloqueo, clave temporal, recuperación de contraseña por enlace, mantenimiento de entidades, tipos y
funcionarios (con altas, bajas y ediciones), auditoría con el usuario correcto, etc.

El pipeline (`.github/workflows/ci.yml`) ejecuta las tres cosas en cada push y pull request.

## Pendiente (mejoras del PDF)

Conexión real con el ECU 911 (se simula), reportes en otros idiomas, agrupar reportes repetidos, calificar la atención,
tiempos máximos por tipo de incidente, y el despliegue en Render (`render.yaml` y el job `desplegar` del CI, comentados).
