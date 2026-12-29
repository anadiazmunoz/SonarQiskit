package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.SemanticAnalyzer;
import static org.sonarsource.plugins.qiskit.quality.ModifiabilityRules.*;

/** Adapted from SyntheticAssessmentTest at 0a9eaf5. Evidence here is test-only. */
class CatalogEvidenceTest {
    @Test void syntheticImport() {
        var doc=new SourceDocument("m.py","from qiskit import QuantumCircuit\nqc=QuantumCircuit(1)\n");
        var analyzer=new QualityAnalyzer();
        assertTrue(analyzer.analyze(doc).contains("QCR06\tm.py\tCOMPLIANT"));
        assertTrue(analyzer.analyze(new SourceDocument("m.py","from qiskit import Missing"))
            .contains("QCR06\tm.py\tUNRESOLVED"));
        var entry=new ApiEvidence("qiskit.QuantumCircuit",ModelConfig.API,"synthetic-public",Visibility.PUBLIC,Lifecycle.ACTIVE,Truth.NO);
        var context=new QualityAnalyzer.Context("synthetic-public",false,Set.of(),false,Map.of(entry.symbol,entry));
        assertTrue(analyzer.evaluate(new SemanticAnalyzer().analyze(doc),context).contains("QCR06\tm.py\tCOMPLIANT"));
    }

    @Test void historicalRemovalLeavesOtherSitesUnknown() {
        var doc=new SourceDocument("m.py","from qiskit import QuantumCircuit\nqc=QuantumCircuit(1,1)\nqc.x(0).c_if(qc.cregs[0],1)\n");
        var context=new QualityAnalyzer.Context("historical",false,Set.of(),true,Map.of());
        var s=new QualityAnalyzer().evaluate(new SemanticAnalyzer().analyze(doc),context);
        assertEquals(1,s.lines().filter(line->line.contains("QCR08\tm.py\tVIOLATION") && line.contains("InstructionSet.c_if")).count());
        assertFalse(s.contains("IRQ_MODIF\tIRQ\t"));
    }

    @Test void documentedScope() {
        var sdk=ApiCatalog.sdk();
        assertEquals(155,sdk.size());
        for (String name:List.of("transpile","circuit.Parameter","circuit.QuantumCircuit.rx",
                "circuit.QuantumCircuit.compose","circuit.QuantumCircuit.assign_parameters"))
            assertEquals(Visibility.PUBLIC,sdk.get("qiskit."+name).visibility);
        assertEquals(Visibility.NON_PUBLIC,sdk.get("qiskit.circuit.controlflow.box.BoxContext").visibility);
        assertNull(sdk.get("qiskit_aer.AerSimulator"));
        assertNull(sdk.get("qiskit.circuit.Unknown"));
    }
}
