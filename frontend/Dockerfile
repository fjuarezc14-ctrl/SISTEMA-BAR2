# ==========================================================
# Imagen de producción del Frontend Angular 22 + Proxy Nginx
# Prerrequisito: haber ejecutado `npm run build` en App/frontend
# (o usar Dockerfile.multistage para compilar dentro de Docker).
# ==========================================================
FROM nginx:1.27-alpine

# Configuración de Nginx (SPA Angular + proxy inverso /api -> bar-backend:8080)
COPY nginx.conf /etc/nginx/conf.d/default.conf

# Copiar compilado de producción de Angular (@angular/build:application)
COPY dist/jaranabar-frontend/browser /usr/share/nginx/html

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD wget -q --spider http://127.0.0.1/ || exit 1

CMD ["nginx", "-g", "daemon off;"]
