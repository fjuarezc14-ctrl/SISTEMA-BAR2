# ==========================================================
# Etapa 1: Compilación y empaquetado del artefacto JAR
# ==========================================================
FROM maven:3.9-eclipse-temurin-21 AS builder

WORKDIR /build

# Copiar descriptor y código fuente, y compilar el JAR ejecutable
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests -B

# ==========================================================
# Etapa 2: Imagen liviana de ejecución (JRE 21 sobre glibc)
# Nota: Se utiliza Debian/Ubuntu (no Alpine) para compatibilidad
# nativa de la librería JNI de sqlite-jdbc.
# ==========================================================
FROM eclipse-temurin:21-jre

WORKDIR /app

# Crear usuario no-root, directorio persistente para SQLite y directorio de archivos subidos.
# /app/uploads se crea con dueño appuser para que el volumen nombrado herede los permisos de escritura.
RUN groupadd -r appgroup && useradd -r -g appgroup appuser \
    && mkdir -p /app/data /app/uploads \
    && chown -R appuser:appgroup /app \
    && chmod 750 /app/uploads

COPY --from=builder /build/target/*.jar /app/app.jar
RUN chown appuser:appgroup /app/app.jar

USER appuser

EXPOSE 8080

# TZ: zona horaria del bar por defecto (docker-compose la sobrescribe con APP_TIMEZONE)
ENV TZ=America/Lima \
    SPRING_PROFILES_ACTIVE=prod \
    SERVER_PORT=8080 \
    APP_UPLOADS_DIR=/app/uploads

HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
    CMD curl -fsS http://localhost:8080/api/v1/categorias > /dev/null || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
