# Production image: one container serving both the API and the built React app.
#
# Nothing here needs Docker installed locally — Render (or any platform that
# builds from a repo) executes this in its own cloud. Local development is
# unchanged: mvn spring-boot:run and npm run dev, exactly as before.

# ---------------------------------------------------------------- frontend
FROM node:22-alpine AS frontend

WORKDIR /app

# Dependencies first, so a source-only change does not reinstall node_modules.
COPY frontend/package.json frontend/package-lock.json* ./
RUN npm ci

COPY frontend/ ./
RUN npm run build

# ---------------------------------------------------------------- backend
FROM maven:3.9-eclipse-temurin-21 AS backend

WORKDIR /build

# Same trick for Maven: resolve dependencies against the POM alone so they are
# cached independently of the source.
COPY backend/pom.xml ./
RUN mvn -q -B dependency:go-offline

COPY backend/src ./src

# The built SPA goes onto the classpath, which is what makes this a single
# origin. SpaResourceConfig serves it and handles the client-route fallback.
COPY --from=frontend /app/dist ./src/main/resources/static

RUN mvn -q -B clean package -DskipTests

# ---------------------------------------------------------------- runtime
FROM eclipse-temurin:21-jre AS runtime

WORKDIR /app

# Unprivileged: a container that never needs to write outside /tmp has no
# business running as root.
RUN groupadd --system clinic && useradd --system --gid clinic clinic

COPY --from=backend /build/target/*.jar app.jar
RUN chown clinic:clinic app.jar
USER clinic

# The platform supplies PORT (Koyeb, Render and Fly all do); application.yml
# reads ${PORT:8080}, so nothing here is hard-coded to one provider.
EXPOSE 8080

# Tuned for a small free instance:
#   MaxRAMPercentage  sizes the heap from whatever the platform actually grants
#                     the container, rather than an -Xmx guessed here that would
#                     be wrong on every tier but one.
#   UseSerialGC       a parallel collector's overhead is not worth paying below
#                     roughly one vCPU.
#   TieredStopAtLevel keeps the JIT at C1. Slightly slower steady state, but a
#                     noticeably faster start and less memory — the right trade
#                     when a free instance sleeps and must wake quickly.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
