FROM node:24-bookworm-slim AS frontend
WORKDIR /build/frontend
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS backend
WORKDIR /build
COPY backend/pom.xml backend/pom.xml
WORKDIR /build/backend
RUN mvn -B dependency:go-offline
COPY backend/src/ src/
COPY --from=frontend /build/frontend/dist/ /build/frontend/dist/
RUN mvn -B -Prelease -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-jammy AS release
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=backend /build/backend/target/campusforge-0.1.0-SNAPSHOT.jar /app/campusforge.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/campusforge.jar"]
