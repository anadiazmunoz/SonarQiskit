# Installation and rollback

1. Use a staging server with Python analysis enabled. Keep the existing JARs, server backup and exported profiles. The previous plugin key was `qiskit`. The new key is `qiskitmeasurement`. Plan for new metric identities, separate profile activation and new history. Existing UI widgets and analyses are not migrated automatically.
2. Build from the repository root with JDK 17 and Maven 3.9 using `mvn clean verify`. The compiler targets Java 11. The server and scanner have their own runtime requirements. Place both release files together and run `shasum -a 256 -c sonar-qiskit-measurement-2.0.0.jar.sha256`. Stop on any mismatch. Rebuilds can differ in timestamps.
3. Stop the staging server, move any earlier SonarQiskit JAR outside the plugin directory and place just the new SonarQiskit JAR in `$SONARQUBE_HOME/extensions/plugins/`. For Docker, persist that directory. Restart and confirm the installed plugin and version. Retain the Python analyzer.
4. Copy or create a Python quality profile. Activate QCR01 through QCR13 under the Qiskit repository as needed. Assign the profile to the project. Issue visibility depends on activation. Raw measurements are independent of rule activation.
5. Scan the README example. Wait for the background task to succeed. Inspect the file component with the measures API and keep the TSV from the scanner working directory, normally .scannerwork. The TSV may contain source information. Keep it private.
6. For rollback, stop the test server, restore the previous extensions and profile, then restart. Use a matching backup if a full return to the previous server state is required.

## Multiple SDKs

SonarBraket 1.0.0 and SonarPennyLane 1.0.0 can be installed alongside this JAR. Select separate files with explicit imports. Use the profiles for Braket 1.125.0 and PennyLane 0.43.1. Check the sqkm_, sbk_ and spl_ namespaces separately. Leave sonar.qiskit.project unset. Setting it to true explicitly selects all eligible Python sources and bypasses automatic SDK filtering. Do not use it on a mixed project.

## Advanced inputs

The bundled SDK catalog is the default. sonar.qiskit.catalog accepts a local alternative for controlled use. A different catalog changes the context. No seed is required by default. sonar.qiskit.requiredSeeds accepts TRANSPILER, SIMULATOR or both separated by a comma. The optional sonar.qiskit.review input is for independently documented facts at unresolved QCR04, QCR11 or QCR13 sites. Keep review files private. A missing measurement must not be interpreted as a zero.
