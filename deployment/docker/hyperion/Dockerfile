# Build from the repository root. The base and the canonical harnesses pin the JDK, wrapper, Maven and dependencies.
# One image serves both Java build tools: Gradle (PLAIN_GRADLE, GRADLE_GRADLE) and Maven (PLAIN_MAVEN, MAVEN_MAVEN).
ARG JAVA_IMAGE=eclipse-temurin:25.0.5.1_2-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677
FROM ${JAVA_IMAGE}

ARG MAVEN_SHA512=7d3df2acfb4fd2a6e0e2bd19509e336484cc7c205e6c26bdba4cf5656a6513ee64d97e8de0350eb484b8e905c9b4b0058b9a14086293fed788599b593a3c16ff

# Fetch the pinned Maven distribution from Reposilite. ADD checks SHA-256, then verify Apache's SHA-512.
ADD --checksum=sha256:b1700e1b386c37af31b844749c33b478b7074646af6bd7f399eede47538176a1 \
    https://reposilite.aet.cit.tum.de/releases/org/apache/maven/apache-maven/3.10.3/apache-maven-3.10.3-bin.tar.gz /tmp/maven.tar.gz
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

# Warm the cache with only Reposilite. Save the original repository blocks for the offline checks.
RUN sed -i \
        -e '/\/\/ %static-code-analysis-start%/,/\/\/ %static-code-analysis-stop%/d' \
        -e '/\/\/ %sequential-start%/,/\/\/ %sequential-stop%/d' \
        -e 's/${studentWorkingDirectoryNoSlash}/assignment\/src/g' \
        -e 's/${exerciseNamePomXml}/hyperion-readiness/g' build.gradle settings.gradle \
    && sed -i.mirror -e 's#${mavenCentralMirrorUrl}#https://reposilite.aet.cit.tum.de/releases#g' \
        -e '/mavenCentral()/d' -e '/mavenLocal()/d' -e '/gradlePluginPortal()/d' build.gradle settings.gradle \
    && chmod +x gradlew \
    && ./gradlew --no-daemon clean compileJava compileTestJava test \
    && mkdir -p /root/.gradle/init.d \
    && echo 'gradle.startParameter.offline = true' > /root/.gradle/init.d/offline.init.gradle \
    && chmod o+x /root && chmod -R a+rX /root/.gradle

# Gradle keys the cache by repository URL. Keep the mirror available for exercises without one.
COPY gradle/isolated-repositories.init.gradle /root/.gradle/init.d/repositories.init.gradle
RUN --network=none for file in build.gradle settings.gradle; do \
        sed '/\/\/ %maven-central-mirror-start%/,/\/\/ %maven-central-mirror-stop%/d' "$file.mirror" > "$file" || exit 1; \
    done \
    && ./gradlew --no-daemon clean compileJava compileTestJava test \
    && for file in build.gradle settings.gradle; do \
        sed -e '/\/\/ %maven-central-mirror-\(start\|stop\)%/d' \
            -e 's#${mavenCentralMirrorUrl}#https://maven-central-mirror.invalid/releases#g' "$file.mirror" > "$file" \
        && grep -q maven-central-mirror.invalid "$file" || exit 1; \
    done \
    && ./gradlew --no-daemon clean compileJava compileTestJava test \
    && rm -rf /opt/cache-fixture /root/.gradle/daemon /root/.gradle/notifications

# Both Maven test harnesses resolve different dependency versions (MAVEN_MAVEN pins its own commons-lang3), so each is warmed.
COPY src/main/resources/templates/java/test/maven/projectTemplate/pom.xml /opt/maven-cache-fixture/plain_maven.xml
COPY src/main/resources/templates/java/maven_maven/test/projectTemplate/pom.xml /opt/maven-cache-fixture/maven_maven.xml
COPY src/main/resources/templates/hyperion/readiness/java/solution/ /opt/maven-cache-fixture/assignment/
COPY src/main/resources/templates/hyperion/readiness/java/tests/behavior/ /opt/maven-cache-fixture/test/
COPY src/main/resources/templates/hyperion/readiness/java/tests/structural/ /opt/maven-cache-fixture/test/
COPY src/main/resources/templates/hyperion/readiness/java/tests/SecurityPolicy.yaml /opt/maven-cache-fixture/SecurityPolicy.yaml
WORKDIR /opt/maven-cache-fixture

# Mirror every dependency and plugin repository, including those declared by transitive dependencies.
COPY <<'EOF' /root/.m2/settings.xml
<settings>
  <mirrors>
    <mirror>
      <id>reposilite</id>
      <url>https://reposilite.aet.cit.tum.de/releases</url>
      <mirrorOf>*</mirrorOf>
    </mirror>
  </mirrors>
</settings>
EOF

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
# Gradle verification copies the image's Gradle home, including the offline setting and cache, into private tmpfs;
# Maven verification reads /root/.m2/repository as a read-only tail and writes only to a private /tmp repository.
WORKDIR /workspace
USER 1000:1000
