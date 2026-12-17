# ---- 1) compilar ----
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund --ignore-scripts
COPY . .
RUN ./node_modules/.bin/ng build --configuration production

# ---- 2) servir con nginx ----
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY proxy_comun.conf /etc/nginx/proxy_comun.conf
COPY --from=build /app/dist/alerta-quito-interfaz/browser /usr/share/nginx/html
# En compose los servicios se llaman identidad, catalogo y reportes; en otro entorno se cambian con estas variables.
ENV IDENTIDAD_UPSTREAM=http://identidad:8080 \
    CATALOGO_UPSTREAM=http://catalogo:8080 \
    REPORTES_UPSTREAM=http://reportes:8080
# El asistente de ayuda (la barra final es necesaria: quita el prefijo /chatbot/).
ENV CHATBOT_UPSTREAM=http://chatbot:8000/
EXPOSE 80
