# SonarQiskit measurement and rule reference

## 43 registered file metrics

Each key below is an integer. The label in the second column identifies the raw observation. A file can contain multiple circuits and scopes. Inspect the selection TSV for the underlying observations and coverage.

| SonarQube key | Observation | Meaning |
|---|---|---|
| sqkm_cw | CW | Declared qubits, including unused qubits. |
| sqkm_cd | CD | Depth of unitary gates in dependency layers. |
| sqkm_parallel_layers | parallel_layers | Layers with more than one unitary gate. |
| sqkm_npue | NPUE | Unitary gates acting on quantum operands. |
| sqkm_np_cp1 | NP_CP1 | Unitary gates with at least three quantum operands. |
| sqkm_np_cp2 | NP_CP2 | Unitary gates with two quantum operands. |
| sqkm_np_cp3 | NP_CP3 | Single-qubit unitary gates. |
| sqkm_n | N | Nodes in the quantum dependency graph. |
| sqkm_e | E | Distinct directed dependency edges. |
| sqkm_p | P | Connected components ignoring edge direction. |
| sqkm_c | C | Distinct quantum control qubits. |
| sqkm_igdq | IGDQ | Elementary dependency-graph index, distinct from a property score. |
| sqkm_nrec | NREC | Distinct qubits used in the trace. |
| sqkm_nq_mfin | NQ_MFIN | Used qubits with an unconditional final measurement and retained result. |
| sqkm_nmi | NMI | Intermediate measurement events with later use or result dependency. |
| sqkm_nodm | NODM | Subsequent operations on a path following measurement. |
| sqkm_nanc | NAnc | Distinct ancillary qubits identified by type or designation. |
| sqkm_n_anc_named | N_Anc_named | Ancillary qubits identified by register designation. |
| sqkm_n_anc_typed | N_Anc_typed | Ancillary qubits identified by explicit type. |
| sqkm_nufq | NUFQ | Distinct quantum functional units in scope. |
| sqkm_nopslocal | NOPSLOCAL | Local operations accumulated for a functional unit. |
| sqkm_o | O | Local operations per unit instance. |
| sqkm_d | D | Local dependency depth in layers per instance. |
| sqkm_npe | NPE | Local operations involving resources shared across units. |
| sqkm_npi | NPI | Distinct neighboring functional units. |
| sqkm_ncpa | NCPA | Maximal candidate pattern classes with parameter variation. |
| sqkm_ncpr | NCPR | Candidate classes with a reusable implementation witness. |
| sqkm_ncpd | NCPD | Classes demonstrating multiple configurations of one implementation. |
| sqkm_npc_q | NPC_Q | Eligible three-operation windows. |
| sqkm_npd_q | NPD_Q | Eligible windows with a disjoint normalized match. |
| sqkm_opd_q | OPD_Q | Distinct operation occurrences covered by duplicated windows. |
| sqkm_opt_q | OPT_Q | Evaluable logical operation occurrences for duplication analysis. |
| sqkm_quantum_source_statements | quantum_source_statements | Distinct recognized source statements for construction and operations. |
| sqkm_irq_analiz_napp | IRQ_ANALIZ_NAPP | Applicable opportunities for analyzability rules. |
| sqkm_irq_analiz_nirq | IRQ_ANALIZ_NIRQ | Violations among applicable opportunities for analyzability rules. |
| sqkm_irq_modul_napp | IRQ_MODUL_NAPP | Applicable opportunities for modularity rules. |
| sqkm_irq_modul_nirq | IRQ_MODUL_NIRQ | Violations among applicable opportunities for modularity rules. |
| sqkm_irq_modif_napp | IRQ_MODIF_NAPP | Applicable opportunities for modifiability rules. |
| sqkm_irq_modif_nirq | IRQ_MODIF_NIRQ | Violations among applicable opportunities for modifiability rules. |
| sqkm_irq_reut_napp | IRQ_REUT_NAPP | Applicable opportunities for reusability rules. |
| sqkm_irq_reut_nirq | IRQ_REUT_NIRQ | Violations among applicable opportunities for reusability rules. |
| sqkm_irq_prob_napp | IRQ_PROB_NAPP | Applicable opportunities for testability rules. |
| sqkm_irq_prob_nirq | IRQ_PROB_NIRQ | Violations among applicable opportunities for testability rules. |

## 13 rules in the qiskitmeasurement repository

| Key | Registered label | Evidence route |
|---|---|---|
| QCR01 | Repeated measurement of unchanged state | Analyzability |
| QCR02 | Unnecessary classical register | Analyzability |
| QCR03 | Unused declared qubit | Analyzability |
| QCR04 | Circuit incorporation requiring integration | Modularity |
| QCR05 | Discarded composition | Modularity |
| QCR06 | Import outside public API | Modifiability |
| QCR07 | Gate added after optimized transpilation | Modifiability |
| QCR08 | Removed or deprecated API | Modifiability |
| QCR09 | Duplicated operation window | Duplication windows |
| QCR10 | Parameter variation observation | Parameter candidates |
| QCR11 | Missing subcircuit encapsulation | Reusability |
| QCR12 | Required seed absent | Testability |
| QCR13 | Uncontrolled stochastic extension | Testability |

QCR09 contributes duplication evidence. QCR10 records candidate patterns. Neither enters an IRQ count. A candidate is not a violation. Some opportunities require explicit review or a reproducibility policy. An inactive rule can still have evidence in the TSV.

## Reading the evidence

Automatic selection uses parsed SDK imports. With one selected file the scanner projects unambiguous resolved integers and active violations with locations. Multiple values for the same key are withheld. With several selected Qiskit files, inspect the selection TSV. A project with no selected files has no Qiskit report.

Read the UTF-8 TSV by its header. Keep the selection digest, model, context, route, unit, key, spans, evidence and coverage together. Preserve repeated observations and paired counts. File measures are a subset of the report.

- A resolved integer can be zero. OBSERVED may also describe a fact without a verdict.
- COMPLIANT and VIOLATION describe applicable opportunities. NOT_APPLICABLE excludes a site.
- EMPTY_POPULATION indicates a verified empty population. The plugin does not assign a conventional property score.
- INCOMPLETE coverage or UNRESOLVED evidence can prevent a measurement. Missing values and failed scans are not zero.
- Only a separate evaluator can interpret these observations as property scores or aggregate results.
