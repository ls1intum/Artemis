#!/bin/bash

# Check for the number of test runs argument.
if [ $# -eq 0 ]; then
    echo "Usage: $0 <number_of_runs>"
    exit 1
fi

# Get the number of test runs from the command line argument.
NUM_RUNS="$1"

DIRECTORY='./build/flaky-test-detection-results'

# Create the directory, if it doesn't exist.
mkdir -p ${DIRECTORY}

# ==================== #
# FLAKY TEST DETECTION #
# ==================== #

for ((run = 1; run <= NUM_RUNS; run++)); do
    # Every fifth run uses MySQL, all others use PostgreSQL.
    # REMOVE_IN_ARTEMIS_11 (MySQL)
    database_type=POSTGRES
    if (( run % 5 == 0 )); then
        database_type=MYSQL
    fi

    # Generate output file name
    TIME=$(date +"%Y-%m-%d_%H:%M:%S")
    output_file="${database_type}_${TIME}_run${run}.log"

    # Run tests with gradlew
    echo "Running tests with $database_type (Run $run)"
    set -o pipefail && ./gradlew --console=plain "-Dartemis.test.database.type=$database_type" \
        test --rerun jacocoTestReport -x webapp jacocoTestCoverageVerification > "${DIRECTORY}/$output_file"

    # Check if tests were successful. If not, rename the output file to indicate failure. Delete the output file if tests were successful.
    if grep -q "BUILD SUCCESSFUL" "${DIRECTORY}/$output_file"; then
        rm "${DIRECTORY}/$output_file"
    else
        mv "${DIRECTORY}/$output_file" "${DIRECTORY}/FAILURE_${output_file}"
    fi

    # Wait a bit before the next run
    sleep 10
done

# ================== #
# FLAKY TEST SUMMARY #
# ================== #

echo "Generating flaky test summary..."

SUMMARY_DIRECTORY="${DIRECTORY}/summary"
mkdir -p "$SUMMARY_DIRECTORY"

SUMMARY_FILE="${SUMMARY_DIRECTORY}/run-summary.txt"
printf "Logfile and Failed Tests\n" > "$SUMMARY_FILE"
for file in "$DIRECTORY"/*.log; do
    if [ -f "$file" ]; then
        printf "\nFailed tests in $(basename "$file"):\n" >> "$SUMMARY_FILE"
        grep "Test >.* FAILED" "$file" >> "$SUMMARY_FILE"
    fi
done

COUNT_FILE="${SUMMARY_DIRECTORY}/failure-count.txt"
printf "Count of Failed Tests\n" > "$COUNT_FILE"
grep "Test >.* FAILED" "$SUMMARY_FILE" | sort | uniq -c | sort -nr >> "$COUNT_FILE"

echo "Tests completed for $NUM_RUNS run(s)."
