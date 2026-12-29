package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.SemanticAnalyzer;
import static org.junit.jupiter.api.Assertions.*;

class ConstructionHistoryTest {
    private static String run(String text) {
        return new QualityAnalyzer().analyze(new SourceDocument("variant.py",
            "from qiskit import QuantumCircuit as C\n"+text));
    }

    private static int value(String report,String key,String unit) {
        return report.lines().map(l->l.split("\t",-1))
            .filter(r->r[4].equals(key)&&r[5].equals(unit)&&r[6].equals("RESOLVED"))
            .mapToInt(r->Integer.parseInt(r[7])).findFirst().orElseThrow(()->new AssertionError(key+" "+unit));
    }

    @Test void immutableSnapshotAndAlias() {
        var s=run("a=C(2); alias=a; alias.x(0); b=a.copy(); a.z(0); b.h(1)");
        assertEquals(2,value(s,"CD","c0"));
        assertEquals(1,value(s,"CD","c1"));
        assertEquals(2,value(s,"NPUE","c1"));
    }
    @Test void mappedCompositionFreezesBeforeLaterMutation() {
        var s=run("a=C(3); b=C(2); a.x(2); b.cx(0,1); a.compose(b,qubits=[2,0],inplace=True); b.z(1)");
        assertEquals(2,value(s,"NPUE","c0"));
        assertEquals(2,value(s,"CD","c0"));
        assertEquals(1,value(s,"E","c0"));
        assertTrue(s.contains("controls=[r0[2]]"));
    }
    @Test void outOfPlaceDoesNotMutateSource() {
        var s=run("a=C(2); b=C(1); a.x(0); b.h(0); c=a.compose(b,[1])");
        assertEquals(1,value(s,"NPUE","c0"));
        assertEquals(2,value(s,"NPUE","c2"));
        assertEquals(1,value(s,"CD","c2"));
    }
    @Test void classicalMapPreservesOverwrite() {
        var s=run("a=C(2,2); b=C(1,1); a.measure(0,1); b.measure(0,0); a.compose(b,[1],[1],inplace=True)");
        assertEquals(1,value(s,"NQ_MFIN","c0"));
        assertEquals(2,value(s,"NREC","c0"));
    }
    @Test void nonInjectiveMappingIsUnknown() {
        assertTrue(run("a=C(2); b=C(2); b.h(1); a.compose(b,[0,0],inplace=True)")
            .contains("CD\tcoverage\tselection\tUNRESOLVED"));
    }
    @Test void directSymbolBinding() {
        String s=run("from qiskit.circuit import Parameter\nt=Parameter('t'); a=C(1); a.rx(t,0); a.assign_parameters({t:2},inplace=True); a.rx(1,0)");
        assertEquals(1,value(s,"NCPA","selection"));
        assertTrue(s.contains("=num:2"));
    }
    @Test void unboundSymbolDoesNotBecomeZero() {
        String s=run("from qiskit.circuit import Parameter\nt=Parameter('t'); a=C(1); a.rx(t,0)");
        assertTrue(s.contains("RP\tcoverage\tselection\tUNRESOLVED"));
        assertEquals(1,value(s,"CD","c0"));
    }
    @Test void helperWithoutImportsAndRepeatedNestedCalls() {
        var docs=Map.of("app",new SourceDocument("app.py","from helper import f as g\nfrom qiskit import QuantumCircuit\nx=QuantumCircuit(1); g(x); g(x)"),
            "helper",new SourceDocument("helper.py","def f(q):\n    def apply(t):\n        t.x(0)\n    apply(q)"));
        String s=new QualityAnalyzer().evaluate(new SemanticAnalyzer().analyze(docs),QualityAnalyzer.Context.ordinary());
        assertEquals(2,value(s,"CD","c0"));
        assertTrue(s.contains("helper.py@"));
    }
    @Test void relabelingResourcesPreservesTopology() {
        var a=run("q=C(3); q.h(0); q.cx(0,2); q.h(1)");
        var b=run("c=C(3); c.h(2); c.cx(2,1); c.h(0)");
        for (String k:List.of("CD","IGDQ","NPUE","NREC","E","N","C","P"))
            assertEquals(value(a,k,"c0"),value(b,k,"c0"));
    }
    @Test void loopAndLinearExpansionAgreeOnGraph() {
        var a=run("q=C(3)\nfor i in range(3):\n    q.x(i)");
        var b=run("q=C(3); q.x(0); q.x(1); q.x(2)");
        for (String k:List.of("CD","IGDQ","NPUE","NREC","E","N","C","P"))
            assertEquals(value(a,k,"c0"),value(b,k,"c0"));
    }
}
