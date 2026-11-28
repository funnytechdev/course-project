# syntax=docker/dockerfile:1
# Build: Temurin JDK 25 + Gradle wrapper; `gradlew build` runs the whole test suite,
# so a failing test fails `docker compose build`. Runtime: Temurin JRE 25 only.

FROM eclipse-temurin:25.0.5.1_2-jdk-noble@sha256:c7eef3dfeb81468533ea48c67bddaa8c7ca916454259e4d0d734d12bcff8e125 AS build
WORKDIR /src
# Wrapper and build script first: dependency downloads are cached between builds.
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN --mount=type=cache,target=/root/.gradle \
    sh ./gradlew --no-daemon --console=plain -q dependencies > /dev/null
COPY src ./src
RUN --mount=type=cache,target=/root/.gradle \
    sh ./gradlew --no-daemon --console=plain build
COPY probe ./probe
RUN javac --release 25 -d /out/probe probe/Probe.java

FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:2ec98aa522c472deadfd2b7c5b39bca680e33ef522a53a72f10789bdf89a6bb5
WORKDIR /app
COPY --from=build /src/build/libs/app.jar /app/app.jar
COPY --from=build /out/probe /opt/probe
COPY --chmod=0755 probe/probe.sh /usr/local/bin/probe
USER 65532:65532
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-Djava.io.tmpdir=/tmp", "-jar", "/app/app.jar"]
