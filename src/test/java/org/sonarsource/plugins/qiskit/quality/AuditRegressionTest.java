package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.SemanticAnalyzer;
import static org.junit.jupiter.api.Assertions.*;

class AuditRegressionTest {
    private static final String HEADER="from qiskit import QuantumCircuit as C, QuantumRegister as R\n";
    private String run(String text) {
        return new QualityAnalyzer().analyze(new SourceDocument("variant.py",HEADER+text));
    }
    private long count(String s,String key) {
        return s.lines().filter(line->line.contains("\t"+key+"\t")).count();
    }
    private int raw(String s,String key) {
        return s.lines().map(l->l.split("\t",-1)).filter(x->x[4].equals(key)&&x[6].equals("RESOLVED"))
            .mapToInt(x->Integer.parseInt(x[7])).findFirst().orElseThrow(()->new AssertionError(key));
    }

    @Test void syntaxErrorBlocksAll() {
        var s=run("broken=C(");
        assertEquals(16,count(s,"coverage"));
        assertFalse(s.contains("EMPTY_POPULATION"));
        assertTrue(s.contains("diagnostic"));
    }
    @Test void brokenSiblingBlocksSelection() {
        var p=new SemanticAnalyzer().analyze(Map.of("a",new SourceDocument("a.py",HEADER+"q=C(2)"),
            "b",new SourceDocument("b.py","if :")));
        String s=new QualityAnalyzer().evaluate(p,QualityAnalyzer.Context.ordinary());
        assertFalse(s.contains("EMPTY_POPULATION"));
        assertEquals(16,s.lines().filter(l->l.contains("coverage\tselection\tUNRESOLVED")).count());
    }
    @Test void explicitLabel() {
        assertEquals(2,raw(run("data=R(2,name='ancilla')\nx=C(data)"),"N_Anc_named"));
    }
    @Test void variableNameDoesNotDesignate() {
        assertEquals(0,raw(run("ancilla=R(2,'data')\nx=C(ancilla)"),"NAnc"));
    }
    @Test void typedRegister() {
        assertEquals(1,raw(run("from qiskit.circuit import AncillaRegister as A\nx=C(A(1),R(2))"),"N_Anc_typed"));
    }
    @Test void dynamicLabel() {
        assertTrue(run("q=C(R(1,name=label))").contains("AQ\tcoverage\tselection\tUNRESOLVED"));
    }
    @Test void registerAlias() {
        assertEquals(2,raw(run("d=R(2)\ne=d\nq=C(e)\nq.h(d)"),"NREC"));
    }
    @Test void independentRegisters() {
        var s=run("a=R(1)\nb=R(1)\nx=C(a,b)\nx.x(a[0]); x.h(b[0])");
        assertEquals(1,raw(s,"CD"));
        assertEquals(2,raw(s,"P"));
    }
    @Test void independentTemplates() {
        var s=run("a=C(1); b=C(2)\na.x(0); b.x(0)");
        assertEquals(2,count(s,"NUFQ"));
        assertEquals(2,s.lines().filter(l->l.contains("NUFQ") && l.contains("RESOLVED\t1\t")).count());
    }
    @Test void nestedCalls() {
        assertEquals(2,raw(run("def outer(x):\n    def inner(y):\n        y.x(0)\n    inner(x)\nq=C(1)\nouter(q); outer(q)"),"NPUE"));
    }
    @Test void repeatedImplementation() {
        var s=run("def rotate(q,v):\n    q.rx(v,0)\nq=C(1)\nrotate(q,1); rotate(q,2); rotate(q,1)");
        assertEquals(2,raw(s,"NCONF"));
        assertEquals(2,count(s,"configuration"));
    }
    @Test void equivalentNumbers() {
        assertEquals(0,raw(run("q=C(1)\nq.rx(1,0); q.rx(1.0,0)"),"NCPA"));
    }
    @Test void copiedVariants() {
        var s=run("q=C(2)\nq.rx(1,0); q.ry(2,1); q.rx(3,0); q.ry(4,1)");
        assertEquals(1,raw(s,"NCPA"));
        assertEquals(0,raw(s,"NCPR"));
        assertTrue(count(s,"contained")>0);
    }
    @Test void witness() {
        var s=run("q=C(1)\nq.h(0); q.x(0); q.z(0)\nq.h(0); q.x(0); q.z(0)");
        assertEquals(6,raw(s,"OPD_Q"));
        assertEquals(2,s.lines().filter(l->l.contains("witness=c")).count());
    }
    @Test void expandedLoopNotCopy() {
        assertEquals(0,raw(run("q=C(1)\nfor i in range(3):\n    q.x(0); q.h(0); q.z(0)"),"OPD_Q"));
    }
    @Test void conditionAttached() {
        var s=run("q=C(2,1)\nq.measure(0,0)\nq.x(1).c_if(q.cregs[0],1)");
        assertEquals(2,raw(s,"N"));
        assertEquals(1,raw(s,"E"));
        assertEquals(1,raw(s,"NMI"));
        assertEquals(1,raw(s,"NQ_MFIN"));
    }
    @Test void decisionEdges() {
        var s=run("q=C(2,1)\nq.measure(0,0)\nwith q.if_test((q.clbits[0],1)) as alt:\n    q.x(1)\nwith alt:\n    q.h(1)");
        assertEquals(4,raw(s,"N"));
        assertEquals(raw(s,"E"),count(s,"edge"));
        assertEquals(raw(s,"N"),count(s,"node"));
    }
    @Test void dynamicOperand() {
        assertTrue(run("q=C(1)\nq.h(i)").contains("CD\tcoverage\tselection\tUNRESOLVED"));
    }
    @Test void intermediateOverwrite() {
        var s=run("q=C(2,1)\nq.measure(0,0); q.measure(1,0); q.x(0)");
        assertEquals(1,raw(s,"NQ_MFIN"));
        assertEquals(1,raw(s,"NMI"));
    }
    @Test void composeRequiresEvidence() {
        var s=run("q=C(1); sub=C(1)\nsub.h(0)\nq.compose(sub,inplace=True)");
        assertTrue(s.contains("QCR05\tvariant.py\tCOMPLIANT"));
        assertTrue(s.contains("QUS\tcoverage\tselection\tUNRESOLVED"));
    }
    @Test void importedPathAndSymbols() {
        var s=run("q=C(1)");
        assertEquals(4,count(s,"QCR08"));
        assertEquals(1,count(s,"QCR06"));
    }
    @Test void provenanceRequired() {
        assertTrue(run("q=C(1); q.h(0)").contains("QCR07\tvariant.py\tNOT_APPLICABLE"));
    }
    @Test void optimizedMutation() {
        assertTrue(run("from qiskit import transpile\nq=C(1)\nx=transpile(q,optimization_level=3)\nx.h(0)")
            .contains("QCR07\tvariant.py\tVIOLATION"));
    }
    @Test void apiMismatch() {
        var a=new ModifiabilityRules.ApiEvidence("qiskit",ModelConfig.API,"doc",ModifiabilityRules.Visibility.PUBLIC,
            ModifiabilityRules.Lifecycle.ACTIVE,ModifiabilityRules.Truth.NO);
        assertThrows(IllegalArgumentException.class,()->new QualityAnalyzer.Context("v",false,Set.of(),false,Map.of("qiskit.X",a)));
    }
    @Test void duplicateCatalog(@TempDir Path dir) throws Exception {
        String row="qiskit\t2.5.2\tPUBLIC\tACTIVE\tNO\tref\n";
        var file=Files.writeString(dir.resolve("duplicate"),"symbol\tversion\tvisibility\tlifecycle\treplacement\tdocumentation\n"+row+row);
        assertThrows(java.io.IOException.class,()->ApiCatalog.read(file));
    }
    @Test void versionMismatch(@TempDir Path dir) throws Exception {
        var file=Files.writeString(dir.resolve("wrong"),"symbol\tversion\tvisibility\tlifecycle\treplacement\tdocumentation\nqiskit\t1\tPUBLIC\tACTIVE\tNO\tref\n");
        assertThrows(java.io.IOException.class,()->ApiCatalog.read(file));
    }

    @Test void unaliasedDottedPath() {
        var s=run("import qiskit.circuit");
        assertTrue(s.lines().anyMatch(l->l.contains("QCR08") && l.contains("\tCOMPLIANT\t") && l.endsWith(" qiskit.circuit\tOBSERVED")));
    }
    @Test void lexicalImportOnce() {
        var s=run("def never():\n    import qiskit as sdk");
        assertEquals(2,count(s,"QCR06"));
    }
    @Test void sharedResourceBetweenSiblingFunctions() {
        var s=run("def f(x):\n    x.h(0)\ndef g(y):\n    y.z(0)\na=C(1)\nf(a); g(a)");
        assertEquals(2,raw(s,"unit_count"));
        assertEquals(1,raw(s,"NPI"));
        assertEquals(0,raw(s,"implicit"));
    }
    @Test void implicitCrossing() {
        var s=run("a=C(1)\ndef f():\n    a.h(0)\nf(); a.z(0)");
        assertEquals(1,raw(s,"implicit"));
    }

    @Test void unsupportedBroadcastIsNotAThreeQubitGate() {
        var s=run("q=C(3)\nq.cx([0,1],2)");
        assertTrue(s.contains("CCG\tcoverage\tselection\tUNRESOLVED"));
    }
    @Test void sameConditionPreservesWindow() {
        var s=run("q=C(1,1)\nq.x(0).c_if(q.cregs[0],1)\nq.h(0).c_if(q.cregs[0],1)\nq.z(0).c_if(q.cregs[0],1)");
        assertEquals(1,raw(s,"NPC_Q"));
    }
    @Test void reversedKeywordOrder() {
        var s=run("q=C(3)\nq.cx(target_qubit=1,control_qubit=0)\nq.cx(0,2)");
        assertEquals(1,raw(s,"C"));
    }
    @Test void unresolvedCompositionDoesNotProveAbsenceOfPatterns() {
        var s=run("q=C(1); sub=C(1)\nq.compose(sub,inplace=True)");
        assertTrue(s.contains("QD\tcoverage\tselection\tUNRESOLVED"));
        assertTrue(s.contains("RP\tcoverage\tselection\tUNRESOLVED"));
    }
    @Test void measureAllCopyIsNotInPlace() {
        var s=run("q=C(1,1)\nr=q.measure_all(inplace=False)");
        assertTrue(s.contains("QO\tcoverage\tselection\tUNRESOLVED"));
        assertFalse(s.contains("QCR02\tvariant.py\tVIOLATION"));
    }
    @Test void unresolvedFactoryIsNotEmpty() {
        var s=run("q=unknown_factory()\nq.h(0)");
        assertFalse(s.contains("EMPTY_POPULATION"));
    }

    @Test void removalHasEvidenceAndResolvesKnownSymbols() {
        var s=run("q=C(2,1)\nq.measure(0,0)\nq.x(1).c_if(q.cregs[0],1)");
        assertEquals(1,s.lines().filter(l->l.contains("QCR08\tvariant.py\tVIOLATION")).count());
        assertEquals(1,count(s,"api_removal"));
        assertTrue(s.contains("population_QCR08\tselection\tOBSERVED"));
        assertTrue(s.contains("IRQ_MODIF\tNIRQ\tvariant.py\tRESOLVED\t1\t"));
        assertTrue(run("from qiskit import Unknown").contains("population_QCR08\tselection\tPARTIAL"));
    }
    @Test void selectionReportsEachPopulationOnce() {
        var s=run("q=C(1)\nq.measure_all()");
        assertEquals(13,s.lines().filter(l->l.contains("\tinventory\tpopulation_QCR")).count());
        assertEquals(1,count(s,"QCR01"));
        assertEquals(1,count(s,"QCR02"));
        assertEquals(1,count(s,"QCR03"));
    }

    private void review(String body,String rule,Map<QualityAnalyzer.Fact,Boolean> facts) {
        var analyzer=new QualityAnalyzer();
        var source=new SourceDocument("review.py",HEADER+body);
        var program=new SemanticAnalyzer().analyze(source);
        var context=QualityAnalyzer.Context.ordinary();
        String report=analyzer.evaluate(program,context);
        String[] row=report.lines().map(l->l.split("\t",-1)).filter(r->r[4].equals(rule)).findFirst().orElseThrow();
        assertEquals("UNRESOLVED",row[6]);
        String id=row[10].split(" ",2)[0];
        var review=new QualityAnalyzer.Review(row[0],"synthetic-review",Map.of(id,facts));
        String revised=analyzer.evaluate(program,context,review);
        assertTrue(revised.lines().anyMatch(l->l.contains("\t"+rule+"\t") && l.contains("\tVIOLATION\t")));
        assertEquals(facts.size(),count(revised,"review"));
        var changed=new SemanticAnalyzer().analyze(new SourceDocument("review.py",source.text+"\n# edit"));
        assertThrows(IllegalArgumentException.class,()->analyzer.evaluate(changed,context,review));
    }
    @Test void structuralBoundary() {
        review("x=C(1); sub=C(1)\nx.append(sub,[0])","QCR04",
            Map.of(QualityAnalyzer.Fact.STRUCTURAL_INTEGRATION,true));
    }
    @Test void repeatedComponent() {
        review("x=C(1); sub=C(1)\nx.compose(sub,inplace=True)\nx.compose(sub,inplace=True)","QCR11",
            Map.of(QualityAnalyzer.Fact.COMPOSE_REQUIRED,false,QualityAnalyzer.Fact.MODIFIED_BETWEEN_USES,false));
    }
    @Test void stochasticExtension() {
        review("import random\nfrom qiskit.transpiler.basepasses import TransformationPass\n"
            +"class Pass(TransformationPass):\n    def run(self,dag):\n        return random.random()","QCR13",
            Map.of(QualityAnalyzer.Fact.OBSERVABLE_RANDOMNESS,true,QualityAnalyzer.Fact.CONFIGURABLE_SEED,false));
    }
    @Test void scopedSeedRequirement() {
        String body="from qiskit import transpile\nx=C(1)\ny=transpile(x,optimization_level=3)";
        var program=new SemanticAnalyzer().analyze(new SourceDocument("seed.py",HEADER+body));
        var context=new QualityAnalyzer.Context("test",true,Set.of(ReuseTestabilityRules.Seed.TRANSPILER),false,Map.of());
        assertTrue(new QualityAnalyzer().evaluate(program,context).contains("QCR12\tseed.py\tVIOLATION"));
        assertTrue(run(body).contains("QCR12\tvariant.py\tNOT_APPLICABLE"));
    }
    @Test void aggregateImportsAtStatementLevel() {
        var program=new SemanticAnalyzer().analyze(new SourceDocument("imports.py","from qiskit import A as X, B as Y"));
        Map<String,ModifiabilityRules.ApiEvidence> catalog=new HashMap<>();
        for (String symbol:List.of("qiskit.A","qiskit.B"))
            catalog.put(symbol,new ModifiabilityRules.ApiEvidence(symbol,ModelConfig.API,"synthetic",
                ModifiabilityRules.Visibility.NON_PUBLIC,ModifiabilityRules.Lifecycle.DEPRECATED,ModifiabilityRules.Truth.YES));
        var context=new QualityAnalyzer.Context("test",false,Set.of(),false,catalog);
        String s=new QualityAnalyzer().evaluate(program,context);
        assertEquals(1,s.lines().filter(l->l.contains("QCR06\timports.py\tVIOLATION")).count());
        assertEquals(2,s.lines().filter(l->l.contains("QCR08\timports.py\tVIOLATION")).count());
        assertEquals(1,s.lines().filter(l->l.contains("QCR08\timports.py\tUNRESOLVED")).count());
    }
    @Test void unusedCompositionResult() {
        assertTrue(run("q=C(1); r=C(1)\nq.compose(r)").contains("QCR05\tvariant.py\tVIOLATION"));
    }
    @Test void measureAllBeforeAndAfterClassicalAllocation() {
        var s=run("q=C(2)\nq.measure_all()\nq.measure_all()");
        assertEquals(2,s.lines().filter(l->l.contains("QCR01\tvariant.py\tVIOLATION")).count());
        assertEquals(1,s.lines().filter(l->l.contains("QCR02\tvariant.py\tVIOLATION")).count());
    }

    @Test void independentOperandUncertaintyPreservesLocalFactsButBlocksPooling() {
        for (String body:List.of("a=C(1,1)\nb=C(1)\nb.x(i)\na.measure(0,0)\na.measure(0,0)",
                                "a=C(1,1)\na.measure(0,0)\na.measure(0,0)\nb=C(1)\nb.x(i)")) {
            String result=run(body);
            assertTrue(result.contains("QCR01\tvariant.py\tVIOLATION"));
            assertTrue(result.contains("QCR03\tvariant.py\tUNRESOLVED"));
            assertFalse(result.contains("IRQ_ANALIZ\tNAPP\t"));
            assertTrue(result.contains("CD\tcoverage\tselection\tUNRESOLVED"));
        }
    }

    @Test void aliasAndUnknownControlDoNotProveIndependence() {
        String s=run("a=C(1,1)\nb=a\na.measure(0,0)\nb.x(i)\na.measure(0,0)");
        assertFalse(s.contains("QCR01\tvariant.py\tVIOLATION"));
        assertTrue(s.contains("QCR01\tvariant.py\tUNRESOLVED"));
        s=run("a=C(1,1)\na.measure(0,0)\nif flag:\n    a.x(0)\na.measure(0,0)");
        assertFalse(s.contains("QCR01\tvariant.py\tVIOLATION"));
    }
}
