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

static_code_analysis () {
  echo '⚙️ executing static_code_analysis'
  chmod +x ./gradlew
  JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--XX:TieredStopAtLevel=1 -XX:+UseSerialGC}" ./gradlew check -x test
}

final_force_run_post_action () {
  set +e # from now on, we don't exit on errors
  echo '⚙️ executing final_force_run_post_action'
  cd "${INITIAL_WORKING_DIRECTORY}"
  static_code_analysis
}

main () {
  if [[ "${1}" == "script_sourcing" ]]; then
    return 0 # just source to use the methods in the subshell, no execution
  fi
  local _script_name
  _script_name=${BASH_SOURCE[0]:-$0}
  trap final_force_run_post_action EXIT

  cd "${INITIAL_WORKING_DIRECTORY}"
  bash -c "source ${_script_name} script_sourcing; compile"
  cd "${INITIAL_WORKING_DIRECTORY}"
  bash -c "source ${_script_name} script_sourcing; test"
}

main "${@}"
