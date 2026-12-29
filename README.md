# SonarQiskit

<img width="2172" height="724" alt="sonarQiskit research plugin logo" src="https://github.com/user-attachments/assets/ce6e4ca9-dc67-4310-8e53-b7b32da4c31e" />

## Overview

**SonarQiskit 2.0.0** is a standalone SonarQube Server plugin for static analysis of Python programs written with Qiskit. It measures source code and detects maintainability issues without running circuits or contacting a quantum backend.

## Main Features

- Extends the earlier analyzability plugin with dependency graphs, unit-level evidence, reuse and duplication patterns, readout analysis and rule opportunities.
- Automatic selection by explicit SDK imports. Keep different SDKs in separate files.
- A single JAR with its own parser and measurement algorithms. No SDK installation, other quantum plugin or evaluation service is required.

## Quantum Software Maintainability

The following 16 distinct properties use overlapping evidence. A repeated property has the same identity wherever it appears. Each row has its own rule infringement property.

| Subcharacteristic | Rule infringements | Additional properties supported by measurements |
|---|---|---|
| Analyzability | IRQ_ANALIZ | Circuit width (CW), circuit gate-layer depth (CD), gate structural complexity (CCG), quantum dependency-graph complexity (QCC), quantum observability (QO), ancillary-qubit use (AQ) |
| Modularity | IRQ_MODUL | Quantum-unit size (QUS), inter-unit coupling (QUC), quantum-resource assignment (QRA) |
| Modifiability | IRQ_MODIF | CCG, QCC, quantum duplication (QD) |
| Reusability | IRQ_REUT | Reusable parametrization (RP), QD |
| Testability | IRQ_PROB | CCG, QCC, QUS, QD, QO |

Current QCC describes a dependency graph. The historical cyclomatic metric and historical gate complexity categories are not interchangeable with the new graph index or arity counts. The five dimensions describe evidence coverage. No overall maintainability rating is displayed by this plugin.

The plugin produces measurements and rule evidence. An external evaluator calculates property scores, subcharacteristic scores, overall levels and comparison decisions. Missing measurements must remain missing.

## Metrics and Quality Rules

**43 registered file metrics · 13 registered rules** · [Full catalog](CATALOG.md)

The Python quality profile exposes QCR01 through QCR13. The file measures use the `sqkm_` prefix. Rule activation controls issue reporting. A registered rule can also record observations that are not violations.

## Installation

Download the JAR and checksum from [version 2.0.0](https://github.com/anadiazmunoz/SonarQiskit/releases/tag/v2.0.0) or build with JDK 17 and Maven 3.9 using `mvn clean verify`. The output is `target/sonar-qiskit-measurement-2.0.0.jar`. Follow the [installation and rollback guide](INSTALL.md) to verify the binary, install it in the server extensions directory and activate rules in a Python quality profile.

The plugin key changes from `qiskit` to `qiskitmeasurement`. Back up profiles before upgrading. Existing dashboards and historical measures do not migrate automatically. Leave `sonar.qiskit.project` unset for automatic SDK detection.

## Quick Start

For a first scan,create a file named `circuit.py` in a fresh project directory.

```python
from qiskit import QuantumCircuit

circuit = QuantumCircuit(2)
circuit.h(0)
circuit.cx(0, 1)
```

With the server URL and analysis token provided through SONAR_HOST_URL and SONAR_TOKEN, run:

```sh
sonar-scanner -Dsonar.projectKey=qiskit-bell -Dsonar.sources=circuit.py -Dsonar.python.version=3.11
```

Expect two declared qubits, two unitary gates and two gate layers. Check file measures and the scanner's `sonarqiskit-*.tsv` before cleaning the workspace. The eight programs in [examples](examples) are historical analysis fixtures, not a guarantee of runtime compatibility with a modern SDK.

## Supported Versions and Compatibility

SonarQube Community 26.11.0.134175 with Python analysis, Scanner CLI 8.4.0.16527, scanner Java 21 and a bundled Qiskit 2.5.2 API catalog. The catalog does not install Qiskit. Only statically supported constructions are measured. Dynamic imports, ambiguous bindings, runtime-generated circuits, unresolved control flow and implicit resource relationships can limit coverage.

Automatic mode requires a parsed Qiskit import. Ordinary Python, comments, lookalike methods and recognized mixed-SDK files are excluded. Separate SDK files may coexist in one project. For a selection of several Qiskit files, the sensor writes selection-level evidence. Direct file measures and issues require exactly one selected Qiskit file. See [scope and missing measurements](CATALOG.md).

SonarQiskit 2.0.0, SonarBraket 1.0.0 and SonarPennyLane 1.0.0 can coexist. Use automatic detection and separate source files. Mixed SDK imports in a single file are outside the supported scope. Protect scanner evidence because it can contain source identifiers.

## Documentation

[Installation](INSTALL.md) · [Metrics and rules](CATALOG.md) · [Release notes](RELEASE.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)

## Related Research

These publications provide research context for static measurement.

- [Towards a set of metrics for hybrid (quantum/classical) systems maintainability](https://doi.org/10.3897/jucs.99348) · Journal of Universal Computer Science
- [Service engineering for quantum computing: Ensuring high-quality quantum services](https://doi.org/10.1016/j.infsof.2024.107643) · Information and Software Technology
- [Implementing an environment for hybrid software evaluation](https://doi.org/10.1016/j.scico.2024.103109) · Science of Computer Programming
- [SonarQiskit: Extending SonarQube for Quantum Code Quality Analysis](https://doi.org/10.2139/ssrn.6029171) · SSRN preprint

## Citation

Use [CITATION.cff](CITATION.cff) for this software release. Include the version and selected SDK profile when reporting results.

Díaz-Muñoz, A. SonarQiskit (version 2.0.0) [Software]. [GitHub](https://github.com/anadiazmunoz/SonarQiskit/releases/tag/v2.0.0).

### Research references in BibTeX

```bibtex
@article{diazmunoz2024environment,
  title = {Implementing an environment for hybrid software evaluation},
  author = {D{\'i}az-Mu{\~n}oz, Ana and Rodr{\'i}guez, Mois{\'e}s and Piattini, Mario},
  journal = {Science of Computer Programming},
  volume = {236},
  pages = {103109},
  year = {2024},
  issn = {0167-6423},
  doi = {10.1016/j.scico.2024.103109},
  publisher = {Elsevier},
  note = {Part of special issue: Quantum Programming for Software Engineering},
  url = {https://doi.org/10.1016/j.scico.2024.103109}
}

@article{diazmunoz2026sonarqiskit,
  title = {SonarQiskit: Extending SonarQube for Quantum Code Quality Analysis},
  author = {D{\'i}az-Mu{\~n}oz, Ana and Oviedo, Jes{\'u}s Ram{\'o}n and Verdugo, Javier and Rodr{\'i}guez, Mois{\'e}s and Cruz-Lemus, Jos{\'e} A.},
  year = {2026},
  publisher = {SSRN},
  doi = {10.2139/ssrn.6029171},
  url = {https://doi.org/10.2139/ssrn.6029171},
  note = {Available at SSRN}
}

@article{diazmunoz2025quantumservice,
  title = {Service engineering for quantum computing: Ensuring high-quality quantum services},
  author = {D{\'i}az, Ana and Alvarado-Valiente, Jaime and Romero-\'Alvarez, Javier and Moguel, Enrique and Garcia-Alonso, Jose and Rodr{\'i}guez, Mois{\'e}s and Garc{\'i}a-Rodr{\'i}guez, Ignacio and Murillo, Juan M.},
  journal = {Information and Software Technology},
  volume = {179},
  pages = {107643},
  year = {2025},
  issn = {0950-5849},
  doi = {10.1016/j.infsof.2024.107643},
  publisher = {Elsevier},
  url = {https://doi.org/10.1016/j.infsof.2024.107643}
}

@article{diazmunoz2024metrics,
  title = {Towards a set of metrics for hybrid (quantum/classical) systems maintainability},
  author = {Mu{\~n}oz, Ana D{\'i}az and Monje, M. Rodr{\'i}guez and Velthuis, M. G. P.},
  journal = {Journal of Universal Computer Science},
  volume = {30},
  number = {1},
  pages = {25--48},
  year = {2024},
  doi = {10.3897/jucs.99348},
  url = {https://doi.org/10.3897/jucs.99348}
}
```
## Author and Maintainer

[Ana Díaz-Muñoz](https://orcid.org/0000-0001-6515-8835) is the author of the original project contributions and the maintainer.

## License

[EUPL-1.2](LICENSE). See [attribution and third-party notices](NOTICE.md) for inherited components.
