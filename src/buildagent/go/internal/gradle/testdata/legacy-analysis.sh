#!/usr/bin/env bash
set -e
cd /var/tmp/testing-dir
export INITIAL_WORKING_DIRECTORY=${PWD}
script () {
  echo '⚙️ executing script'
  # feel free to remove the code surrounding your script and split your script into multiple phases
  cd /var/tmp/testing-dir
  local tmp_file=$(mktemp)
  cat << '  __LEGACY_INNER_SCRIPT_END__' > "${tmp_file}"  # two leading spaces are intentional as the final script will be indented be for a phase
  #!/usr/bin/env bash
  set -e

  gradle () {
    echo '⚙️ executing gradle'
    chmod +x ./gradlew
    ./gradlew clean test checkstyleMain pmdMain --continue
  }

  main () {
    gradle
  }

  main "${@}"

  __LEGACY_INNER_SCRIPT_END__
  chmod +x "${tmp_file}"
  "${tmp_file}" "$@"
}

main () {
  if [[ "${1}" == "script_sourcing" ]]; then
    return 0 # just source to use the methods in the subshell, no execution
  fi
  local _script_name
  _script_name=${BASH_SOURCE[0]:-$0}
  cd "${INITIAL_WORKING_DIRECTORY}"
  bash -c "source ${_script_name} script_sourcing; script"
}

main "${@}"
