# SonarQiskit 2.0.0

Standalone static analysis of Qiskit Python source. This release registers 43 file metrics and 13 Python rules in SonarQube. Extends the earlier analyzability plugin with dependency graphs, unit-level evidence, reuse and duplication patterns, readout analysis and rule opportunities.

The plugin key changes from `qiskit` to `qiskitmeasurement`. Back up profiles before upgrading. Existing dashboards and historical measures do not migrate automatically. Leave `sonar.qiskit.project` unset for automatic SDK detection.

Tested on SonarQube Community Build 26.11.0.134175 with Python analysis. Use explicit SDK imports in separate files. Unsupported inputs can yield partial or absent measurements. Scoring requires a separate evaluator.

Download `sonar-qiskit-measurement-2.0.0.jar` and `sonar-qiskit-measurement-2.0.0.jar.sha256` together. Run `shasum -a 256 -c sonar-qiskit-measurement-2.0.0.jar.sha256` before installation. Verify the installed key `qiskitmeasurement` and version `2.0.0`.

[Installation and rollback](https://github.com/anadiazmunoz/SonarQiskit/blob/v2.0.0/INSTALL.md) · [Metric and rule catalog](https://github.com/anadiazmunoz/SonarQiskit/blob/v2.0.0/CATALOG.md) · [License](https://github.com/anadiazmunoz/SonarQiskit/blob/v2.0.0/LICENSE) · [Notices](https://github.com/anadiazmunoz/SonarQiskit/blob/v2.0.0/NOTICE.md)
