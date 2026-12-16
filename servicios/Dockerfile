# Un solo Dockerfile para los tres servicios Java; cual se construye lo decide el argumento SERVICIO:
#     docker build --build-arg SERVICIO=identidad -t alerta-identidad ./servicios
# (identidad | catalogo | reportes). El contexto es la carpeta servicios/ porque cada uno usa las bibliotecas
# comun y modelo-negocio.

# ---- 1) compilar ----
FROM maven:3.9-eclipse-temurin-21 AS build
ARG SERVICIO=reportes
WORKDIR /app
COPY pom.xml .
COPY comun ./comun
COPY modelo-negocio ./modelo-negocio
COPY identidad ./identidad
COPY catalogo ./catalogo
COPY reportes ./reportes
# -Dmaven.test.skip: las pruebas corren en el pipeline (CI), no al construir la imagen.
RUN mvn -B -q -Dmaven.test.skip=true -pl ${SERVICIO} -am package

# ---- 2) ejecutar ----
FROM eclipse-temurin:21-jre
ARG SERVICIO=reportes
RUN useradd --system --create-home --uid 1001 alerta \
    && mkdir -p /datos/evidencias && chown -R alerta /datos
USER alerta
WORKDIR /app
COPY --from=build /app/${SERVICIO}/target/${SERVICIO}.jar app.jar

ENV DIRECTORIO_EVIDENCIAS=/datos/evidencias \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 \
    CMD curl -fsS http://localhost:${PORT:-8080}/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
