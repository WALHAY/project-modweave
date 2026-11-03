# syntax=docker/dockerfile:1
FROM node:22.22.0-bookworm-slim AS node
FROM azul/zulu-openjdk:25 AS build
COPY --from=node /usr/local/ /usr/local/
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle redocly.yaml ./
COPY gradle/ gradle/
COPY layers/ layers/
COPY src/ src/
COPY sql/ sql/
COPY openapi/ openapi/
RUN --mount=type=cache,target=/root/.gradle \
    --mount=type=cache,target=/root/.npm \
    chmod +x gradlew && ./gradlew --no-daemon --max-workers=2 bootJar && \
    npx --yes @redocly/cli@2.58.2 bundle openapi/openapi.yaml \
      --output build/generated/openapi/openapi.json

FROM node AS documentation
WORKDIR /docs
COPY README.md ./
RUN --mount=type=cache,target=/root/.npm \
    npx --yes marked@15.0.12 -i README.md -o readme.html

FROM azul/zulu-openjdk:25-jre AS app
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /workspace/build/libs/ModWeave-1.0.0.jar /app/app.jar
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM nginx:1.28.0-alpine AS web
COPY docker/nginx/nginx.conf /etc/nginx/nginx.conf
COPY docker/nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY docker/nginx/proxy.conf /etc/nginx/proxy.conf
COPY --chmod=755 docker/nginx/15-auth.sh /docker-entrypoint.d/15-auth.sh
COPY static/ /usr/share/nginx/html/static/
COPY docker/nginx/pages/ /usr/share/nginx/service/
COPY legacy/modweave.py /usr/share/nginx/html/legacy/modweave.py
COPY README.md /usr/share/nginx/html/documentation/README.md
COPY docs/architecture/*.svg /usr/share/nginx/html/docs/architecture/
COPY docs/lab04.md docs/lab-review.md /usr/share/nginx/html/docs/
COPY --from=build /workspace/build/generated/openapi/openapi.json /usr/share/nginx/html/legacy/openapi.json
COPY --from=documentation /docs/readme.html /usr/share/nginx/html/documentation/rendered.html
