ARG BASE_IMAGE
FROM ${BASE_IMAGE}
WORKDIR /var/tmp/testing-dir
# The context is generated from the checked-in public template by build_gradle_grading_image.py.
# Use the same absolute checkout path, JVM options and task selection as the submitted build.
RUN --network=none --mount=type=bind,target=/opt/gradle-seed \
    set -eu; \
    cp -R /opt/gradle-seed/gradle /opt/gradle-seed/gradlew /opt/gradle-seed/build.gradle /opt/gradle-seed/settings.gradle .; \
    printf '\norg.gradle.configuration-cache=true\n' >> "$HOME/.gradle/gradle.properties"; \
    sh /opt/gradle-seed/grade.sh; \
    ./gradlew --stop; \
    rm -rf gradle gradlew build.gradle settings.gradle build; \
    printf 'org.gradle.configuration-cache.read-only=true\n' >> "$HOME/.gradle/gradle.properties"
