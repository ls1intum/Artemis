#!/bin/bash
# These processes live only in the authoring sandbox. Final grading never consumes their output.
set -eu
cd /tmp/hyperion-feedback
export JAVA_TOOL_OPTIONS="-XX:TieredStopAtLevel=1 -XX:+UseSerialGC"
if [[ $1 == start ]]; then
    export GRADLE_USER_HOME=/tmp/hyperion-gradle-home
    cp -R /workspace/tests project
    (cd project && sh gradlew --offline --daemon -I ../feedback.gradle hyperionFeedback)
    rm -rf project
    for role in solution template; do
        mkdir "$role"
        cp /workspace/tests/build.gradle "$role/"
        mkfifo "$role"/{requests,responses}
        (
            cd "$role"
            exec 3<>requests 4<>responses
            java -Xmx224m @../java.args ../JavaFeedback.java "$role" <&3 >>log 2>&1 || true
            touch stopped
            echo 3 >&4
        ) </dev/null >/dev/null 2>&1 &
    done
    exit 0
fi
[[ $1 == solution || $1 == template ]] || exit 3
cd "$1"
reports="/opt/aiworker/reports/$1"
rm -rf "$reports"
mkdir -p "$reports"
rm -f results.xml
rm -rf lane assignment
if [[ $# == 3 ]]; then
    LANE="$3"
    mkdir lane
    cp -R /workspace/tests/{test,SecurityPolicy.yaml} lane/
    # The worker supplies the grading script fragment alongside this script at runtime.
    # shellcheck source=/dev/null
    BUILD_DIR="$PWD" TEST_DEST="$PWD/lane" source ../isolate.sh
    cp lane/SecurityPolicy.yaml .
    # Only the trusted structural providers may scan the current assignment declarations.
    if [[ $LANE == trusted-structural && -d /workspace/$1/src ]]; then
        mkdir assignment
        cp -R "/workspace/$1/src" assignment/
    fi
else
    cp /workspace/tests/SecurityPolicy.yaml .
fi
exec 3<>requests 4<>responses
[[ ! -e stopped ]] || exit 3
echo "$2" >&3
if ! read -r -t 95 result <&4; then
    touch stopped
    exit 3
fi
rm -rf assignment
if [[ $result == 0 || $result == 1 ]]; then
    mv results.xml "$reports/1__junit.xml"
    if [[ $2 == batch-* ]]; then head -c 4000 log; fi
else
    tail -c 4000 log
fi
: >log
exit "$result"
