# syntax=docker/dockerfile:1
FROM node:22.22.0-bookworm-slim AS node
FROM azul/zulu-openjdk:25 AS build
COPY --from=node /usr/local/ /usr/local/
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle redocly.yaml ./
COPY gradle/ gradle/
COPY layers/ layers/
COPY services/ services/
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

# Build headers-more against precisely the NGINX used by the runtime image.
FROM nginx:1.28.0-alpine AS nginx-modules
RUN apk add --no-cache build-base curl pcre2-dev openssl-dev zlib-dev linux-headers && \
    curl -fsSL https://nginx.org/download/nginx-1.28.0.tar.gz | tar xz -C /tmp && \
    curl -fsSL https://github.com/openresty/headers-more-nginx-module/archive/refs/tags/v0.37.tar.gz | tar xz -C /tmp && \
    cd /tmp/nginx-1.28.0 && \
    ./configure --with-compat --add-dynamic-module=/tmp/headers-more-nginx-module-0.37 && \
    make -j2 modules

FROM web AS web-lab5
COPY --from=nginx-modules /tmp/nginx-1.28.0/objs/ngx_http_headers_more_filter_module.so /usr/lib/nginx/modules/
COPY docker/nginx/lab5-nginx.conf /etc/nginx/nginx.conf
COPY docker/nginx/lab5.conf.template /etc/nginx/templates/default.conf.template
COPY docker/nginx/lab5-proxy.conf /etc/nginx/templates/lab5-proxy.inc.template
COPY docs/lab05.md /usr/share/nginx/html/docs/lab05.md

FROM web-lab5 AS web-lab6
COPY docker/nginx/lab6.conf.template /etc/nginx/templates/default.conf.template
COPY docs/lab06.md /usr/share/nginx/html/docs/lab06.md
