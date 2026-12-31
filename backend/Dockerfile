# syntax=docker/dockerfile:1
#
# Image for one Spring Boot service; build the jars first (./mvnw -DskipTests package), then:
#   docker build --build-arg MODULE=engine-service  -t trading-engine  backend
#   docker build --build-arg MODULE=gateway-service -t trading-gateway backend
#
# The jar is split into Spring Boot's layers (libraries first, our code last), so a code change only
# replaces the small top layer. The split runs on the build machine's own platform and the final
# stage only copies files, so building the arm64 image (Oracle's free server) needs no emulation.

FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jre AS layers
ARG MODULE
WORKDIR /build
COPY ${MODULE}/target/${MODULE}-*-SNAPSHOT.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:25-jre
ARG MODULE
LABEL org.opencontainers.image.source="https://github.com/arfath-abbas/Trading-Dashboard" \
      org.opencontainers.image.description="Trading Dashboard ${MODULE}"
WORKDIR /app
COPY --from=layers /build/extracted/dependencies/ ./
COPY --from=layers /build/extracted/spring-boot-loader/ ./
COPY --from=layers /build/extracted/snapshot-dependencies/ ./
COPY --from=layers /build/extracted/application/ ./
# Heap = 75% of the container's memory limit, so the limit set at run time decides the size;
# stop (and get restarted) instead of limping on after running out of memory
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
# Not root: any unprivileged id works, the app only needs to read /app and write /tmp
USER 10001:10001
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
