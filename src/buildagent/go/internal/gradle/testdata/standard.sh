#!/usr/bin/env bash
set -e
cd /var/tmp/testing-dir
export INITIAL_WORKING_DIRECTORY=${PWD}
compile () {
  echo '⚙️ executing compile'
  chmod +x ./gradlew
  JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--XX:TieredStopAtLevel=1 -XX:+UseSerialGC}" ./gradlew clean compileJava compileTestJava
}

test () {
  echo '⚙️ executing test'
  chmod +x ./gradlew
  JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--XX:TieredStopAtLevel=1 -XX:+UseSerialGC}" ./gradlew test
}

main () {
  if [[ "${1}" == "script_sourcing" ]]; then
    return 0 # just source to use the methods in the subshell, no execution
  fi
  local _script_name
  _script_name=${BASH_SOURCE[0]:-$0}
  cd "${INITIAL_WORKING_DIRECTORY}"
  bash -c "source ${_script_name} script_sourcing; compile"
  cd "${INITIAL_WORKING_DIRECTORY}"
  bash -c "source ${_script_name} script_sourcing; test"
}

main "${@}"
