package org.sonarsource.plugins.qiskit.parser;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DetectorTest {
    private static boolean accepts(String text) {
        return QiskitProjectDetector.isQiskitSource(text);
    }

    @Test void imports() {
        for (String code : List.of("import qiskit", "import qiskit as q", "import sys, qiskit.circuit as qc",
                "from qiskit import QuantumCircuit as QC", "from qiskit.circuit import (\n Parameter as P,\n)",
                "def f():\n    import qiskit as local", "import qiskit.circuit", "import math; import qiskit"))
            assertTrue(accepts(code+"\n"),code);
    }

    @Test void spellingIsNotEvidence() {
        assertFalse(accepts(null));
        for (String code : List.of("", "x.measure(0)", "from braket.circuits import Circuit\nc=Circuit()\nc.measure(0)",
                "import pennylane as qml\na=qml.measure(wires=0)", "class QuantumCircuit: pass",
                "x.reset(); y.compose(x); y.append(x); y.measure_all()", "import tools as qiskit",
                "from tools import qiskit", "import qiskit_extra", "import qiskit_aer",
                "from .qiskit import QuantumCircuit", "__import__('qiskit')", "from qiskit import *",
                "# import qiskit", "s='''a\nimport qiskit\n'''", "from qiskit import ("))
            assertFalse(accepts(code+"\n"),code);
    }

    @Test void rejectMixedFiles() {
        for (String code : List.of("import pennylane, qiskit", "import qiskit as q\nfrom braket.circuits import Circuit",
                "import qiskit\nfrom pennylane import *", "import braket, qiskit, pennylane",
                "import qiskit\ndef f():\n    import braket as b"))
            assertFalse(accepts(code+"\n"), code);
    }

    @Test void mixedProject() {
        var files = List.of("import qiskit as q\n", "import pennylane as qml\nqml.measure(0)\n",
            "x.measure()\n", "import qiskit,braket\n","from qiskit import QuantumCircuit\n");
        assertEquals(List.of(files.get(0),files.get(4)),
            files.stream().filter(DetectorTest::accepts).collect(Collectors.toList()));
        assertTrue(QiskitProjectDetector.isExcludedPath("foo/.venv/circuit.py"));
    }
}
