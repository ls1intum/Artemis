# Build from the repository root. The base and the canonical harnesses pin the JDK, wrapper, Maven and dependencies.
# One image serves both Java build tools: Gradle (PLAIN_GRADLE, GRADLE_GRADLE) and Maven (PLAIN_MAVEN, MAVEN_MAVEN).
ARG JAVA_IMAGE=eclipse-temurin:25.0.5_8-jdk@sha256:b8705e936964c228dfce359e63dbf08f6c69cb380ed1d576b1f6b1064f15567d
FROM ${JAVA_IMAGE}

ARG MAVEN_SHA512=831a8591fe20c8243b1dbe7d71e3244f31d1665b0804b2e825e38cbbe5ce0cafb8338851f90780735568773e0a6cd07bbec107cda0b896b008b861075358b6f6

# Pinned Apache Maven 3.9.16 distribution from Maven Central, whose CDN is faster and more reliable on CI runners than
# archive.apache.org (EOF and TLS handshake timeouts). The base image has neither curl nor wget, so ADD fetches it.
# ADD verifies the SHA-256, the RUN verifies Apache's published SHA-512.
ADD --checksum=sha256:80ffca22aed9e8b9713a232f3394fd81d7f20322df75efdb2b047dbd3e3a23bb \
    https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.tar.gz /tmp/maven.tar.gz
RUN echo "${MAVEN_SHA512}  /tmp/maven.tar.gz" | sha512sum -c - \
    && mkdir -p /opt/maven \
    && tar -xzf /tmp/maven.tar.gz -C /opt/maven --strip-components=1 \
    && rm /tmp/maven.tar.gz \
    && ln -s /opt/maven/bin/mvn /usr/local/bin/mvn

COPY src/main/resources/templates/java/test/gradle/projectTemplate/ /opt/cache-fixture/
COPY src/main/resources/templates/hyperion/readiness/java/solution/ /opt/cache-fixture/assignment/
COPY src/main/resources/templates/hyperion/readiness/java/tests/behavior/ /opt/cache-fixture/test/
COPY src/main/resources/templates/hyperion/readiness/java/tests/structural/ /opt/cache-fixture/test/
WORKDIR /opt/cache-fixture
COPY src/main/resources/templates/hyperion/readiness/java/tests/SecurityPolicy.yaml /opt/cache-fixture/SecurityPolicy.yaml

COPY deployment/docker/hyperion/offline-repository.gradle /opt/hyperion/offline-repository.gradle

# Render the supported non-SCA, non-sequential, public-repository template, just as exercise creation does, and resolve its
# pinned dependencies online. Keep all canonical dependency versions: an offline build is not a different grading harness.
# Then turn the downloaded dependencies into the offline Maven repository of the sandbox, enable the init script that resolves
# every declared repository from it, and drop the download cache. The two offline builds prove that the repository is complete,
# once without and once with a Maven Central mirror, as rendered on an instance that configures one.
RUN mkdir /opt/mirror-fixture && cp build.gradle settings.gradle /opt/mirror-fixture/ \
    && sed -i \
        -e '/\/\/ %static-code-analysis-start%/,/\/\/ %static-code-analysis-stop%/d' \
        -e '/\/\/ %sequential-start%/,/\/\/ %sequential-stop%/d' \
        -e '/\/\/ %maven-central-mirror-start%/,/\/\/ %maven-central-mirror-stop%/d' \
        -e 's/${studentWorkingDirectoryNoSlash}/assignment\/src/g' \
        -e 's/${exerciseNamePomXml}/hyperion-readiness/g' build.gradle settings.gradle \
    && sed -i \
        -e '/\/\/ %static-code-analysis-start%/,/\/\/ %static-code-analysis-stop%/d' \
        -e '/\/\/ %sequential-start%/,/\/\/ %sequential-stop%/d' \
        -e '/\/\/ %maven-central-mirror-\(start\|stop\)%/d' \
        -e 's#${mavenCentralMirrorUrl}#https://maven-central-mirror.invalid/releases#g' \
        -e 's/${studentWorkingDirectoryNoSlash}/assignment\/src/g' \
        -e 's/${exerciseNamePomXml}/hyperion-readiness/g' /opt/mirror-fixture/build.gradle /opt/mirror-fixture/settings.gradle \
    && grep -q maven-central-mirror.invalid /opt/mirror-fixture/build.gradle \
    && grep -q maven-central-mirror.invalid /opt/mirror-fixture/settings.gradle \
    && chmod +x gradlew \
    && ./gradlew --no-daemon clean compileJava compileTestJava test \
    && cache=/root/.gradle/caches/modules-2/files-2.1 \
    && find "$cache" -type f | while IFS= read -r file; do \
        coordinates="${file#"$cache"/}"; group="${coordinates%%/*}"; rest="${coordinates#*/}"; \
        module="${rest%%/*}"; rest="${rest#*/}"; version="${rest%%/*}"; \
        target="/opt/hyperion/gradle-repository/$(printf '%s' "$group" | tr . /)/$module/$version"; \
        mkdir -p "$target" && cp "$file" "$target/${file##*/}" || exit 1; \
    done \
    && rm -rf /root/.gradle/caches/modules-2 \
    && mkdir -p /root/.gradle/init.d && cp /opt/hyperion/offline-repository.gradle /root/.gradle/init.d/ \
    && ./gradlew --no-daemon --offline clean compileJava compileTestJava test \
    && cp /opt/mirror-fixture/build.gradle /opt/mirror-fixture/settings.gradle . \
    && ./gradlew --no-daemon --offline clean compileJava compileTestJava test \
    && rm -rf /opt/cache-fixture /opt/mirror-fixture /root/.gradle/daemon /root/.gradle/notifications \
    && chmod o+x /root && chmod -R a+rX /root/.gradle /opt/hyperion

# Both Maven test harnesses resolve different dependency versions (MAVEN_MAVEN pins its own commons-lang3), so each is warmed.
COPY src/main/resources/templates/java/test/maven/projectTemplate/pom.xml /opt/maven-cache-fixture/plain_maven.xml
COPY src/main/resources/templates/java/maven_maven/test/projectTemplate/pom.xml /opt/maven-cache-fixture/maven_maven.xml
COPY src/main/resources/templates/hyperion/readiness/java/solution/ /opt/maven-cache-fixture/assignment/
COPY src/main/resources/templates/hyperion/readiness/java/tests/behavior/ /opt/maven-cache-fixture/test/
COPY src/main/resources/templates/hyperion/readiness/java/tests/structural/ /opt/maven-cache-fixture/test/
COPY src/main/resources/templates/hyperion/readiness/java/tests/SecurityPolicy.yaml /opt/maven-cache-fixture/SecurityPolicy.yaml
WORKDIR /opt/maven-cache-fixture

# Render the canonical Maven test harnesses the same way, then run the canonical LocalCI phases online and offline.
# At runtime the repository is a read-only tail behind a private one; Maven ignores a tail artifact's origin, so an exercise
# pom that declares a differently named repository (e.g. a Maven Central mirror) still resolves the same pinned artifacts.
RUN sed -i \
        -e '/<!--%static-code-analysis-start%-->/,/<!--%static-code-analysis-stop%-->/d' \
        -e '/<!--%maven-central-mirror-start%-->/,/<!--%maven-central-mirror-stop%-->/d' \
        -e 's#${studentWorkingDirectory}#/assignment/src#g' \
        -e 's#${exerciseNamePomXml}#hyperion-readiness#g' \
        -e 's#${exerciseName}#hyperion-readiness#g' \
        -e 's#${packageName}#de.tum.cit.aet.reference#g' \
        -e 's#${packaging}#jar#g' plain_maven.xml maven_maven.xml \
    && sed -i 's/JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ/JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ/' SecurityPolicy.yaml \
    && for pom in plain_maven.xml maven_maven.xml; do \
        cp "$pom" pom.xml \
        && mvn -B -Dmaven.repo.local=/root/.m2/repository clean compile \
        && mvn -B -Dmaven.repo.local=/root/.m2/repository test \
        && mvn -B -o -Dmaven.repo.local=/root/.m2/repository clean compile \
        && mvn -B -o -Dmaven.repo.local=/root/.m2/repository test \
        || exit 1; \
    done \
    && rm -rf /opt/maven-cache-fixture \
    && chmod -R a+rX /root/.m2

# The supervisor overrides the entrypoint and places every writable path on bounded tmpfs.
# Gradle verification copies the Gradle home (init script and build caches) into /tmp and reads the offline repository in place before running the captured, immutable harness;
# Maven verification reads /root/.m2/repository as a read-only tail and writes only to a private /tmp repository.
WORKDIR /workspace
USER 1000:1000
