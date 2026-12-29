package org.sonarsource.plugins.qiskit.quality;

import java.util.Map;

// Measurement contract only. Historical removal entries retain their original documentation.
final class ModelConfig {
    static final String VERSION = "measurement-tsv-v2";
    static final String API = "2.5.2";
    static final Map<String,String> REMOVED = Map.ofEntries(
        Map.entry("qiskit.circuit.InstructionSet.c_if", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/2.0"),
        Map.entry("qiskit.circuit.Instruction.c_if", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/2.0"),
        Map.entry("qiskit.circuit.Gate.c_if", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/2.0"),
        Map.entry("qiskit.circuit.Instruction.condition", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/2.0"),
        Map.entry("qiskit.Aer", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/1.0"),
        Map.entry("qiskit.providers.aer", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/1.0"),
        Map.entry("qiskit.BasicAer", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/1.0"),
        Map.entry("qiskit.providers.basicaer", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/1.0"),
        Map.entry("qiskit.execute", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/1.0"),
        Map.entry("qiskit.providers.BackendV1", "https://quantum.cloud.ibm.com/docs/en/api/qiskit/release-notes/2.0"));
}
