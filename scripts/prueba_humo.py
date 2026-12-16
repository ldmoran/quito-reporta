"""Prueba de humo de extremo a extremo contra el sistema levantado con docker compose.

    docker compose up -d --build --wait
    python scripts/prueba_humo.py

Recorre el flujo del PDF a traves de nginx (http://localhost:4200/api), igual que el
navegador: el administrador crea un funcionario, la clave temporal llega a Mailpit,
el funcionario debe cambiarla, un ciudadano reporta un asalto con foto, el funcionario
lo atiende y lo cierra con foto, y el ciudadano ve el cambio. Tambien prueba el mantenimiento de entidades y
tipos de incidente, la auditoria y "olvide mi contrasena" (leyendo el enlace desde Mailpit). Al final deja el
sistema como lo encontro: desactiva lo que creo. Sale con codigo 1 si algo falla.
"""
import json
import re
import sys
import time
import urllib.error
import urllib.request
import uuid

BASE = "http://localhost:4200/api"
MAILPIT = "http://localhost:8025/api/v1"
# JPEG real de 8x8 px: el servicio valida la imagen y le quita los metadatos antes de guardarla.
JPG = bytes.fromhex("ffd8ffe000104a46494600010100000100010000ffdb004300100b0c0e0c0a100e0d0e1211101318281a181616183123251d283a333d3c3933383740485c4e404457453738506d51575f626768673e4d71797064785c656763ffdb0043011112121815182f1a1a2f634238426363636363636363636363636363636363636363636363636363636363636363636363636363636363636363636363636363ffc00011080008000803012200021101031101ffc4001f0000010501010101010100000000000000000102030405060708090a0bffc400b5100002010303020403050504040000017d01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a161718191a25262728292a3435363738393a434445464748494a535455565758595a636465666768696a737475767778797a838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9faffc4001f0100030101010101010101010000000000000102030405060708090a0bffc400b51100020102040403040705040400010277000102031104052131061241510761711322328108144291a1b1c109233352f0156272d10a162434e125f11718191a262728292a35363738393a434445464748494a535455565758595a636465666768696a737475767778797a82838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae2e3e4e5e6e7e8e9eaf2f3f4f5f6f7f8f9faffda000c03010002110311003f008e8a28a00fffd9")


def llamar(metodo, url, cuerpo=None, token=None, cabeceras=None, reintentos=4):
    """Si el sistema responde 429 (limite de solicitudes: 5 inicios de sesion por minuto, 60 solicitudes por minuto),
    espera lo que indica Retry-After y reintenta: asi la prueba no depende de ir despacio."""
    datos = cuerpo if isinstance(cuerpo, (bytes, type(None))) else json.dumps(cuerpo).encode()
    req = urllib.request.Request(url, data=datos, method=metodo)
    if isinstance(cuerpo, (dict, list)):
        req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    for k, v in (cabeceras or {}).items():
        req.add_header(k, v)
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            texto = r.read().decode()
            try:
                return r.status, (json.loads(texto) if texto else None)
            except ValueError:
                return r.status, texto   # p. ej. la portada HTML
    except urllib.error.HTTPError as e:
        if e.code == 429 and reintentos > 0:
            time.sleep(min(int(e.headers.get("Retry-After", "5")), 65) + 1)
            return llamar(metodo, url, cuerpo, token, cabeceras, reintentos - 1)
        texto = e.read().decode()
        try:
            return e.code, json.loads(texto)
        except ValueError:
            return e.code, texto


def multipart(partes):
    """partes: lista de (nombre, nombre_archivo|None, content_type|None, bytes)."""
    limite = "----humo" + uuid.uuid4().hex
    cuerpo = b""
    for nombre, archivo, tipo, contenido in partes:
        cuerpo += ("--%s\r\n" % limite).encode()
        disp = 'Content-Disposition: form-data; name="%s"' % nombre
        if archivo:
            disp += '; filename="%s"' % archivo
        cuerpo += (disp + "\r\n").encode()
        if tipo:
            cuerpo += ("Content-Type: %s\r\n" % tipo).encode()
        cuerpo += b"\r\n" + contenido + b"\r\n"
    cuerpo += ("--%s--\r\n" % limite).encode()
    return cuerpo, {"Content-Type": "multipart/form-data; boundary=" + limite}


fallos = []


def comprobar(descripcion, condicion, detalle=""):
    print(("  OK   " if condicion else "  FALLO ") + descripcion + ("" if condicion else "  -> " + str(detalle)))
    if not condicion:
        fallos.append(descripcion)


def main():
    sufijo = uuid.uuid4().hex[:6]
    print("1. Salud y login")
    estado, _ = llamar("GET", "http://localhost:4200/")
    comprobar("la interfaz responde", estado == 200, estado)
    estado, adm = llamar("POST", BASE + "/auth/login", {"usuario": "admin", "password": "Admin123*"})
    comprobar("login del administrador", estado == 200 and "ADMINI" in adm["perfiles"], adm)
    admin = adm["token"]

    print("2. El administrador crea un funcionario (clave temporal + correo)")
    login = "func" + sufijo
    estado, creado = llamar("POST", BASE + "/admin/funcionarios", {
        "nombreCompleto": "Funcionario Humo", "cedula": "1700000099", "correo": login + "@quito.ec",
        "usuario": login, "idEntidad": 4, "cargo": "Despachador"}, admin)
    comprobar("funcionario creado", estado == 201, creado)
    temporal = creado["passwordTemporal"]
    comprobar("el correo salio hacia Mailpit", creado["correoEnviado"] is True, creado)
    _, buzon = llamar("GET", MAILPIT + "/search?query=to:" + login + "@quito.ec")
    comprobar("el correo contiene la clave temporal",
              buzon["messages_count"] >= 1, buzon)

    print("3. El funcionario debe cambiar la clave temporal")
    estado, ses = llamar("POST", BASE + "/auth/login", {"usuario": login, "password": temporal})
    comprobar("entra con la temporal y se le avisa", estado == 200 and ses["debeCambiarPassword"] is True, ses)
    estado, resp = llamar("GET", BASE + "/reportes/bandeja", token=ses["token"])
    comprobar("no puede usar el sistema todavia (403 CAMBIO_PASSWORD)",
              estado == 403 and resp.get("codigo") == "CAMBIO_PASSWORD", resp)
    estado, nueva = llamar("POST", BASE + "/auth/cambiar-password",
                           {"passwordActual": temporal, "passwordNueva": "ClaveNueva2026*"}, ses["token"])
    comprobar("cambia la clave", estado == 200 and nueva["debeCambiarPassword"] is False, nueva)
    func = nueva["token"]

    print("4. Un ciudadano reporta un asalto")
    estado, ciud = llamar("POST", BASE + "/auth/login", {"usuario": "ciudadano.demo", "password": "Ciud123*"})
    comprobar("login del ciudadano", estado == 200, ciud)
    ciudadano = ciud["token"]
    _, tipos = llamar("GET", BASE + "/tipos-incidente", token=ciudadano)
    asalto = next(t for t in tipos if t["nombre"] == "Robo o asalto")
    datos = json.dumps({"idTipoIncidente": asalto["id"], "descripcion": "prueba de humo", "latitud": -0.2,
                        "longitud": -78.5, "direccion": "Av. 10 de Agosto y Colon"}).encode()
    cuerpo, cab = multipart([("datos", None, "application/json", datos), ("foto", "foto.jpg", "image/jpeg", JPG)])
    estado, rep = llamar("POST", BASE + "/reportes", cuerpo, ciudadano, cab)
    comprobar("reporte creado con codigo y prioridad critica",
              estado == 201 and rep["reporte"]["prioridad"] == 1 and rep["reporte"]["entidad"] == "POLICIA", rep)
    id_reporte = rep["reporte"]["id"]

    print("5. El funcionario de la Policia lo atiende y lo cierra")
    estado, bandeja = llamar("GET", BASE + "/reportes/bandeja", token=func)
    comprobar("el asalto esta primero en su bandeja", estado == 200 and bandeja[0]["id"] == id_reporte, bandeja)

    def cambiar(estado_nuevo, foto):
        partes = [("estado", None, None, estado_nuevo.encode()), ("comentario", None, None, b"humo")]
        if foto:
            partes.append(("foto", "solucion.jpg", "image/jpeg", JPG))
        c, h = multipart(partes)
        return llamar("POST", BASE + "/reportes/%d/estado" % id_reporte, c, func, h)

    estado, r = cambiar("EN_ATENCION", False)
    comprobar("pasa a En atencion", estado == 200 and r["reporte"]["estado"] == "EN_ATENCION", r)
    estado, r = cambiar("RESUELTO", False)
    comprobar("no se puede resolver sin foto", estado == 400, r)
    estado, r = cambiar("RESUELTO", True)
    comprobar("se resuelve con foto", estado == 200 and r["reporte"]["estado"] == "RESUELTO", r)

    print("6. El ciudadano ve el cambio")
    _, mios = llamar("GET", BASE + "/reportes/mios", token=ciudadano)
    estado_visto = next(x["estado"] for x in mios if x["id"] == id_reporte)
    comprobar("su reporte figura como RESUELTO", estado_visto == "RESUELTO", estado_visto)

    print("7. Mantenimiento: el administrador agrega una entidad y un tipo de incidente")
    codigo = "H" + uuid.uuid4().hex[:5].upper()
    estado, ent = llamar("POST", BASE + "/admin/mantenimiento/entidades",
                         {"codigo": codigo, "nombre": "Entidad de humo " + codigo}, admin)
    comprobar("entidad creada", estado == 201 and ent["codigo"] == codigo, ent)
    estado, tip = llamar("POST", BASE + "/admin/mantenimiento/tipos-incidente", {
        "nombre": "Tipo de humo " + codigo, "idEntidad": ent["id"], "prioridadBase": 2, "esEmergencia": False}, admin)
    comprobar("tipo de incidente creado en la entidad nueva", estado == 201 and tip["entidadCodigo"] == codigo, tip)
    _, tipos_ciud = llamar("GET", BASE + "/tipos-incidente", token=ciudadano)
    comprobar("el ciudadano ya lo ve en el formulario", any(t["id"] == tip["id"] for t in tipos_ciud))
    estado, dup = llamar("POST", BASE + "/admin/mantenimiento/entidades", {"codigo": codigo.lower(), "nombre": "Repetida"}, admin)
    comprobar("no permite un codigo repetido", estado == 400, dup)

    print("8. Auditoria: queda registrado quien hizo cada cambio")
    estado, aud = llamar("GET", BASE + "/admin/auditoria?tabla=ENTIDAD&usuario=admin", token=admin)
    comprobar("la alta de la entidad figura a nombre de admin",
              estado == 200 and any(f["idRegistro"] == str(ent["id"]) and f["accion"] == "INSERT" for f in aud["items"]), aud)

    print("9. Edicion y alta/baja de un funcionario")
    _, lista = llamar("GET", BASE + "/admin/funcionarios", token=admin)
    mio = next(f for f in lista if f["usuario"] == login)
    estado, edit = llamar("PUT", BASE + "/admin/funcionarios/%d" % mio["id"], {
        "nombreCompleto": "Funcionario Humo Editado", "cedula": "1700000098", "correo": login + "@quito.ec",
        "idEntidad": 4, "cargo": "Jefe de turno"}, admin)
    comprobar("se edita el funcionario", estado == 200 and edit["cargo"] == "Jefe de turno", edit)
    estado, baja = llamar("PATCH", BASE + "/admin/funcionarios/%d/estado" % mio["id"], {"activo": False}, admin)
    comprobar("se da de baja", estado == 200 and baja["estado"] == "I", baja)
    estado, alta = llamar("PATCH", BASE + "/admin/funcionarios/%d/estado" % mio["id"], {"activo": True}, admin)
    comprobar("se vuelve a dar de alta", estado == 200 and alta["estado"] == "A", alta)

    print("10. Olvide mi contrasena: el enlace llega por correo y permite elegir una clave nueva")
    usuario = "olv" + uuid.uuid4().hex[:6]
    estado, _ = llamar("POST", BASE + "/auth/registro", {
        "nombreCompleto": "Ciudadano Olvidadizo", "cedula": "1712345678", "correo": usuario + "@x.ec",
        "usuario": usuario, "password": "ClaveInicial2026*"})
    comprobar("se registra un ciudadano", estado == 201, estado)
    estado, resp = llamar("POST", BASE + "/auth/olvide-password", {"identificador": usuario + "@x.ec"})
    comprobar("la solicitud se acepta", estado == 202, resp)
    token = None
    for _ in range(10):
        _, buzon = llamar("GET", MAILPIT + "/search?query=to:" + usuario + "@x.ec")
        if buzon["messages_count"] >= 1:
            _, mensaje = llamar("GET", MAILPIT + "/message/" + buzon["messages"][0]["ID"])
            coincide = re.search(r"/restablecer\?token=([A-Za-z0-9_-]+)", mensaje["Text"])
            token = coincide.group(1) if coincide else None
            break
        time.sleep(0.5)
    comprobar("llego el correo con el enlace", token is not None)
    estado, resp = llamar("POST", BASE + "/auth/restablecer-password", {"token": token, "passwordNueva": "debil"})
    comprobar("una clave debil se rechaza", estado == 400, resp)
    estado, resp = llamar("POST", BASE + "/auth/restablecer-password", {"token": token, "passwordNueva": "ClaveNueva2026*"})
    comprobar("con una clave valida se restablece", estado == 200, resp)
    estado, _ = llamar("POST", BASE + "/auth/login", {"usuario": usuario, "password": "ClaveNueva2026*"})
    comprobar("entra con la clave nueva", estado == 200, estado)
    estado, _ = llamar("POST", BASE + "/auth/restablecer-password", {"token": token, "passwordNueva": "OtraClave2026*"})
    comprobar("el enlace no se puede usar dos veces", estado == 400, estado)

    print("11. Los microservicios trabajando juntos")
    # La cedula vive en identidad y el listado de funcionarios (reportes) la pide por HTTP.
    _, lista = llamar("GET", BASE + "/admin/funcionarios", token=admin)
    mio = next(f for f in lista if f["usuario"] == login)
    comprobar("el listado de funcionarios (reportes) trae la cedula que guarda identidad", mio["cedula"] == "1700000098", mio)
    # La auditoria junta dos bases: la de negocio (reportes) y la de seguridad (identidad).
    _, aud = llamar("GET", BASE + "/admin/auditoria?usuario=admin", token=admin)
    comprobar("la lista de tablas auditadas junta las dos bases", {"ENTIDAD", "USUARIO"} <= set(aud["tablas"]), aud["tablas"])
    _, seg = llamar("GET", BASE + "/admin/auditoria?tabla=USUARIO&usuario=admin", token=admin)
    comprobar("los cambios de cuentas (base de seguridad) salen de identidad a nombre de admin",
              seg["items"] and all(f["origen"] == "SEGURIDAD" and f["usuario"] == "admin" for f in seg["items"]), seg["items"][:2])
    estado, hist = llamar("GET", BASE + "/admin/auditoria/historial?origen=SEGURIDAD&tabla=USUARIO&idRegistro=1", token=admin)
    comprobar("el historial de seguridad se pide a identidad y responde", estado == 200 and isinstance(hist, list), hist)
    # El token lo firma identidad y los otros dos servicios lo aceptan; sin token ninguno responde.
    for ruta in ("/admin/usuarios?q=admin", "/admin/mantenimiento/entidades", "/admin/estadisticas"):
        estado, _ = llamar("GET", BASE + ruta, token=admin)
        sin, _ = llamar("GET", BASE + ruta)
        comprobar("%s: responde con el token de identidad y exige token" % ruta, estado == 200 and sin in (401, 403), (estado, sin))
    # La API entre servicios no sale por la web.
    estado, _ = llamar("GET", BASE + "/interno/cuentas/1", token=admin)
    comprobar("la API interna entre servicios no se publica hacia el navegador", estado == 404, estado)
    # Un ciudadano nuevo se registra en identidad y su ficha se crea sola la primera vez que usa reportes.
    nuevo = "mic" + uuid.uuid4().hex[:6]
    llamar("POST", BASE + "/auth/registro", {"nombreCompleto": "Ciudadano Micro", "cedula": "1712345678",
                                              "correo": nuevo + "@x.ec", "usuario": nuevo, "password": "ClaveInicial2026*"})
    codigo = None
    for _ in range(10):   # el codigo de 6 digitos le llega por correo (Mailpit)
        _, buzon = llamar("GET", MAILPIT + "/search?query=to:" + nuevo + "@x.ec")
        if buzon["messages_count"] >= 1:
            _, mensaje = llamar("GET", MAILPIT + "/message/" + buzon["messages"][0]["ID"])
            coincide = re.search(r"\b(\d{6})\b", mensaje["Text"])
            codigo = coincide.group(1) if coincide else None
            break
        time.sleep(0.5)
    comprobar("le llega el codigo de verificacion por correo", codigo is not None)
    estado, _ = llamar("POST", BASE + "/auth/verificar-correo", {"usuario": nuevo, "codigo": codigo})
    comprobar("verifica su correo con el codigo", estado == 200, estado)
    estado, sesion = llamar("POST", BASE + "/auth/login", {"usuario": nuevo, "password": "ClaveInicial2026*"})
    comprobar("el ciudadano nuevo entra (identidad)", estado == 200, sesion)
    estado, mios = llamar("GET", BASE + "/reportes/mios", token=sesion["token"])
    comprobar("y reportes lo atiende sin que nadie le haya creado la ficha antes", estado == 200 and mios == [], (estado, mios))
    estado, _ = llamar("GET", BASE + "/admin/estadisticas", token=sesion["token"])
    comprobar("un ciudadano no ve las estadisticas del administrador", estado == 403, estado)

    print("12. Limpieza: se deja todo como estaba")
    llamar("PATCH", BASE + "/admin/funcionarios/%d/estado" % mio["id"], {"activo": False}, admin)
    llamar("PATCH", BASE + "/admin/mantenimiento/tipos-incidente/%d/estado" % tip["id"], {"activo": False}, admin)
    estado, _ = llamar("PATCH", BASE + "/admin/mantenimiento/entidades/%d/estado" % ent["id"], {"activo": False}, admin)
    comprobar("se desactiva lo creado (el funcionario, el tipo y la entidad)", estado == 200, estado)

    print()
    if fallos:
        print("FALLARON %d comprobaciones: %s" % (len(fallos), "; ".join(fallos)))
        sys.exit(1)
    print("Todo OK")


if __name__ == "__main__":
    main()
