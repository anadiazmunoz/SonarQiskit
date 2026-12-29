package org.sonarsource.plugins.qiskit.quality;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import java.util.List;

class MeasurementTest {
    private String run(String text) {
        return new QualityAnalyzer().analyze(new SourceDocument("m.py","from qiskit import QuantumCircuit\n"+text));
    }

    @Test void noFinalNewlineAndNoScores() {
        String s=run("q=QuantumCircuit(2,2)\nq.h(0)\nq.cx(0,1)\nq.measure([0,1],[0,1])");
        assertTrue(s.contains("\tCD\tCD\tc0\tRESOLVED\t2\t"));
        assertTrue(s.contains("\tQO\tQO\tc0\tRESOLVED\t2\t2\t"));
        assertTrue(s.contains("\tIRQ_ANALIZ\tIRQ\tm.py\tRESOLVED\t0\t4\t"));
        assertFalse(s.contains("score"));
        assertTrue(s.contains("\tIRQ_MODIF\tIRQ\tm.py\tRESOLVED\t0\t7\t"));
    }

    @Test void incompleteIsNotEmpty() {
        String s=run("q=QuantumCircuit(2)\nq.h(int(input()))");
        assertTrue(s.contains("\tCD\tcoverage\tselection\tUNRESOLVED"));
        assertFalse(s.contains("\tCD\tcoverage\tselection\tEMPTY_POPULATION"));
        assertTrue(run("q=QuantumCircuit(2)").contains("\tCD\tcoverage\tselection\tEMPTY_POPULATION"));
    }

    @Test void duplicationTiesAndReuseSlotsAreDistinct() {
        var a=PatternTest.block("a","q0","num:1","num:1");
        var b=PatternTest.block("b","q1","num:2","num:3");
        assertNotEquals(PatternNormalizer.key(a,true),PatternNormalizer.key(b,true));
        assertEquals(PatternNormalizer.reuseShape(a),PatternNormalizer.reuseShape(b));
        assertEquals(1,MaximalPatternDetector.detect(List.of(a,b),true).candidates.size());
    }

    @Test void oneUnitAndBarrier() {
        String s=run("q=QuantumCircuit(2)\nq.x(0)\nq.barrier()");
        assertTrue(s.contains("\tIRQ_ANALIZ\tIRQ\tm.py\tRESOLVED\t1\t2\t"));
        assertTrue(s.contains("\tZERO_DENOMINATOR\t0\t0\t"));
    }
}
