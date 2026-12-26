## Test Repository instructions

### Test tool & command
Tests will be run using the command `./gradlew clean test`.


### Project structure
Make sure that the package structure of your test classes is equivalent to the
package structure of your base and solution repository.
Otherwise, during the test run Gradle will not be able to find the imported
classes in your test files.

For local development with the exercise or solution repository as a Gradle composite build:

1. Open the test repository as a Gradle project in IntelliJ IDEA.
2. Clone the exercise or solution repository into `${studentParentWorkingDirectoryName}/` **inside the test repository**. This directory is already ignored by Git. Ares expects the Java sources inside the grading project, and the generated `assignmentSrcDir` points to this checkout.
3. In the test repository's `settings.gradle`, add `includeBuild('${studentParentWorkingDirectoryName}')`.
4. In the `dependencies` block of the test repository's `build.gradle`, add `testImplementation(':${exerciseNamePomXml}')` for the exercise or `testImplementation(':${exerciseNamePomXml}-Solution')` for the solution. The included repository keeps its exercise-specific Gradle name.
5. Reload the Gradle project in IntelliJ IDEA. Run `./gradlew clean test` from the test repository to grade the selected checkout.

Keep these composite-build settings local. LocalCI checks out the submission into the configured assignment directory.

### Sequential test runs
In case you have enabled sequential test runs when creating the exercise a
special folder structure of the test repository is used to differentiate
structural and behavior tests:

1. Structural test files must be placed in the folder `structural`.
2. Behavior test files must be placed in the folder `behavior`.

**Files in other folders will not be executed!**


### Static Code Analysis
The `build.gradle` contains dependencies for the execution of static code
analysis, if the option is active for this programming exercise.
