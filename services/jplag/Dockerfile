FROM --platform=$BUILDPLATFORM docker.io/library/eclipse-temurin:25.0.5_8-jdk@sha256:884a2f8692cc1e2c7e21f95914adf0ae0eafee9a7eb663a12169cc44468256ec AS build
WORKDIR /src
COPY gradlew ./
COPY gradle/wrapper gradle/wrapper
COPY services/jplag services/jplag
RUN --mount=type=cache,target=/root/.gradle/caches \
    ./gradlew --no-daemon -p services/jplag :worker:installDist && mkdir /worker-scratch

FROM docker.io/library/eclipse-temurin:25.0.5_8-jdk@sha256:884a2f8692cc1e2c7e21f95914adf0ae0eafee9a7eb663a12169cc44468256ec
COPY --from=build /src/services/jplag/worker/build/install/artemis-jplag /opt/jplag
COPY --from=build --chown=65532:65532 /worker-scratch /work
COPY LICENSE services/jplag/NOTICE /usr/share/licenses/artemis-jplag/
WORKDIR /work
USER 65532:65532
ENV JPLAG_WORK_DIR=/work
ENV JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=/work -XX:MaxRAMPercentage=20"
ENTRYPOINT ["java", "-cp", "/opt/jplag/lib/*", "de.tum.cit.aet.jplag.worker.Main"]
