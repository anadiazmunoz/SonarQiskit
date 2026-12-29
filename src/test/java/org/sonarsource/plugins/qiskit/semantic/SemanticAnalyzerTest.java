package org.sonarsource.plugins.qiskit.semantic;

import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Action.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Type.*;

class SemanticAnalyzerTest {
    private static final String HEADER = "from qiskit import QuantumCircuit as QC\n";
    private static final String START = HEADER+"q=QC(3,3)\n";
    private final SemanticAnalyzer analyzer = new SemanticAnalyzer();

    private Program analyze(String text) {
        Program p = analyzer.analyze(new SourceDocument("m.py",text));
        assertTrue(p.modules.get("m.py").syntax.root.isPresent(),text);
        return p;
    }

    private static List<String> operations(Program p) {
        return p.operations.stream().map(o->o.name).collect(Collectors.toList());
    }

    @TestFactory Stream<DynamicTest> historical() {
        return Stream.of("Bernstein-Vazirani","Deutsch-Jozsa","Grover","Phase-Estimation","Shor",
            "Simon","TSP","Teleportation").map(name->DynamicTest.dynamicTest(name,()->{
                Path path = Path.of("examples",name+"_Qiskit.py");
                var doc = new SourceDocument(path.toString(),Files.readString(path));
                Program p = analyzer.analyze(doc);
                assertEquals(1,p.circuits.size());
                assertTrue(p.diagnostics.isEmpty(),()->p.diagnostics.get(0).reason);
                assertTrue(p.operations.stream().anyMatch(op->op.action==MEASURE));
                for (Invocation op:p.operations) {
                    assertEquals(doc.id,op.site.span.sourceId);
                    assertTrue(doc.slice(op.site.span).contains("."+op.name+"("));
                    if (op.action!=CONDITION) assertSame(p.circuits.get(0),op.receiver.orElseThrow());
                    if (op.action==MEASURE) {
                        assertEquals(2,op.operands().size());
                        assertTrue(Set.of(CLASSICAL,BIT).contains(op.operands().get(1).type));
                    }
                }
            }));
    }

    @Test void identitiesAndAliases() {
        Program p = analyze("import qiskit as k\nfrom qiskit.circuit import AncillaRegister as A\n"
            +"n=1+2\nr=k.QuantumRegister(n)\na=A(1)\nc=k.ClassicalRegister(3)\n"
            +"q=k.QuantumCircuit(r,a,c)\nx=q\nx.cx(r[0],a[0])\nx.measure(r,c)\n"
            +"x=k.QuantumCircuit(1)\nx.h(0)\nq.measure(r[2],c[2])");
        assertEquals(2,p.circuits.size());
        assertEquals(3,p.registers.get(0).number.orElseThrow());
        assertEquals(ANCILLA,p.registers.get(1).type);
        var cx = p.operations.get(0);
        assertSame(p.registers.get(0),cx.operands().get(0).members.get(0));
        assertSame(p.registers.get(1),cx.operands().get(1).members.get(0));
        assertEquals(QUANTUM,p.operations.get(1).operands().get(0).type);
        assertSame(p.circuits.get(1),p.operations.get(2).receiver.orElseThrow());
        assertSame(p.circuits.get(0),p.operations.get(3).receiver.orElseThrow());
        assertEquals(BIT,p.operations.get(3).operands().get(1).type);
    }

    @Test void definitionsAndExpansion() {
        Program p = analyze(START+"def wrapper(c: QC, i: int=1) -> QC:\n"
            +"    def inner(t, j):\n        t.x(j)\n    inner(c,i)\n    return c\n"
            +"def unused(c):\n    c.y(0)\nwrapper(q)\nwrapper(q,i=2).h(0)");
        assertEquals(3,p.definitions.size());
        assertEquals(Kind.ANNOTATION,p.definitions.get(0).child(2).kind);
        assertEquals(1,p.originalCalls.stream().filter(n->n.child(0).value.equals("y")).count());
        assertEquals(List.of("x","x","h"),operations(p));
        Invocation first = p.operations.get(0), second = p.operations.get(1);
        assertSame(first.site,second.site);
        assertEquals(5,first.site.span.line);
        assertEquals(2,first.path.size());
        assertEquals(10,first.path.get(0).span.line);
        assertEquals(11,second.path.get(0).span.line);
        assertEquals(1,first.operands().get(0).number.orElseThrow());
        assertEquals(2,second.operands().get(0).number.orElseThrow());
        assertSame(p.definitions.get(0),p.calls.get(1).definition.orElseThrow().origin);
    }

    @Test void modulesAndMethods() {
        Program p = analyzer.analyze(Map.of("lib",new SourceDocument("lib.py",
            "class Builder:\n    def apply(self,q):\n        q.z(0)"),
            "main",new SourceDocument("main.py",START+"from lib import Builder as B\nb=B()\nb.apply(q)")));
        assertEquals(List.of("z"),operations(p));
        assertEquals("lib.py",p.operations.get(0).site.span.sourceId);
        assertEquals("main.py",p.operations.get(0).path.get(0).span.sourceId);
        assertEquals(INSTANCE,p.modules.get("main").symbols.get("b").type);
    }

    @Test void symbolicAndComposition() {
        Program p = analyze(START+"from qiskit.circuit import Parameter\nt=Parameter('t')\n"
            +"s=QC(1)\ns.rx(t,0)\ng=s.to_gate()\nq.append(g,[1])\nr=q.compose(s,qubits=[2])");
        assertEquals(List.of("rx","to_gate","append","compose"),operations(p));
        assertEquals(SYMBOL,p.operations.get(0).parameters().get(0).type);
        var g = p.operations.get(2).parameters().get(0);
        assertSame(p.circuits.get(1),g.members.get(0));
        assertEquals(1,p.operations.get(2).operands().get(0).members.get(0).number.orElseThrow());
        assertSame(p.circuits.get(1),p.operations.get(3).parameters().get(0));
        assertNotSame(p.circuits.get(0),p.modules.get("m.py").symbols.get("r"));
    }

    @Test void configurationAndTransforms() {
        Program p = analyze(START+"from qiskit import transpile as tr\nfrom qiskit_aer import AerSimulator\n"
            +"backend=AerSimulator(seed_simulator=42)\nr=tr(q,backend,seed_transpiler=7)\nbackend.run(r,shots=99)");
        assertEquals(CONFIGURE,p.operations.get(0).action);
        assertEquals(TRANSPILE,p.operations.get(1).action);
        assertEquals(7,p.operations.get(1).keywords.get("seed_transpiler").number.orElseThrow());
        assertEquals(EXECUTE,p.operations.get(2).action);
        assertSame(p.operations.get(1).result().orElseThrow(),p.operations.get(2).positional.get(0));
    }

    @Test void boundedControl() {
        Program p = analyze(START+"for i in range(3):\n    if i<2:\n        q.x(i)\n    else:\n        q.y(i)\n"
            +"j=0\nwhile j<2:\n    q.z(j)\n    j=j+1\nfor k in (0,1): q.h(k)");
        assertEquals(List.of("x","x","y","z","z","h","h"),operations(p));
        assertEquals(4,p.controls.size());
        assertEquals(2,p.operations.get(2).operands().get(0).number.orElseThrow());
    }

    @Test void noSpeculativeBranches() {
        Program p = analyze(START+"x=q\nif flag:\n    x=QC(2)\nx.z(0)\nfor i in unknown:\n    q.x(i)\n"
            +"with q.if_test((0,1)):\n    q.h(0)");
        assertEquals(List.of("if_test"),operations(p));
        assertEquals(State.PARTIAL,p.modules.get("m.py").symbols.get("x").state);
        assertEquals(3,p.controls.size());
        assertTrue(p.diagnostics.stream().anyMatch(d->d.state==State.UNKNOWN));
    }

    @Test void nonQuantumAndShadowing() {
        Program p = analyze("# import qiskit\ns='QuantumCircuit(3)'\nclass C:\n    def x(self,i): pass\nc=C()\nc.x(0)");
        assertTrue(p.circuits.isEmpty());
        assertTrue(p.operations.isEmpty());
        assertTrue(analyze(START+"def f():\n    q.x(0)\n    q=0\nf()").operations.isEmpty());
    }

    @Test void recursionDynamicAndUnknownSize() {
        Program p = analyze(HEADER+"q=QC(n)\ndef a(): b()\ndef b(): a()\na()\ngetattr(q,op)(0)\nq.x(i)");
        assertEquals(State.PARTIAL,p.circuits.get(0).state);
        assertTrue(p.circuits.get(0).number.isEmpty());
        assertTrue(p.diagnostics.stream().anyMatch(d->d.reason.startsWith("Recursive")));
        assertEquals(State.PARTIAL,p.operations.get(0).state());
        assertEquals(List.of("x"),operations(p));
    }

    @Test void limitsAndSyntaxFailure() {
        Program p = analyze(START+"for j in range(1000000000): q.x(j)");
        assertTrue(p.operations.isEmpty());
        assertTrue(p.diagnostics.stream().anyMatch(d->d.state==State.UNSUPPORTED));
        assertEquals(State.ERROR,analyzer.analyze(new SourceDocument("bad","if :")).diagnostics.get(0).state);
    }
    @Test void lexicalAndExpandedViews() {
        Program p = analyze(START+"def gate(c): c.h(0)\ndef dormant(c): c.y(0)\ngate(q); gate(q)");
        assertEquals(3,p.units.size());
        assertEquals(1,p.units.get(1).operationSites.size());
        assertSame(p.units.get(0).definition,p.units.get(1).parent.orElseThrow());
        assertEquals(1,p.units.get(2).calls.size());
        assertTrue(p.units.get(2).operationSites.isEmpty());
        assertEquals(List.of("h","h"),operations(p));
        assertNotEquals(p.operations.get(0).path.get(0).span.column,p.operations.get(1).path.get(0).span.column);
    }

    @Test void explicitBitIdentityAndBounds() {
        Program p = analyze(START+"q.initialize([1,0],0)\nq.barrier()\nq.reset(0)\nq.measure(0,0)\nq.x(3)");
        assertEquals(INITIALIZE,p.operations.get(0).action);
        assertEquals(BARRIER,p.operations.get(1).action);
        assertEquals(RESET,p.operations.get(2).action);
        assertEquals("r0[0]",p.operations.get(2).operands().get(0).name);
        assertEquals("r1[0]",p.operations.get(3).operands().get(1).name);
        assertEquals(State.PARTIAL,p.operations.get(4).state());
    }

    @Test void indirectImportAndSubcircuitFactory() {
        Program p = analyze("import qiskit.circuit as lib\n"
            +"def make():\n    a=lib.QuantumCircuit(1)\n    a.x(0)\n    return a\n"
            +"s=make()\nt=make()\nt.append(s.to_instruction(),[0])");
        assertEquals(2,p.circuits.size());
        assertSame(p.circuits.get(0).origin,p.circuits.get(1).origin);
        assertNotSame(p.circuits.get(0),p.circuits.get(1));
        assertEquals(List.of("x","x","to_instruction","append"),operations(p));
        assertSame(p.circuits.get(1),p.operations.get(3).receiver.orElseThrow());
    }

    @Test void constantAnnotationsAndDefaults() {
        Program p = analyze(START+"i: int=1\ndef f(c,j=i): c.h(j)\ni=2\nf(q)\nf(q,j=i)");
        assertEquals(1,p.operations.get(0).operands().get(0).number.orElseThrow());
        assertEquals(2,p.operations.get(1).operands().get(0).number.orElseThrow());
    }

    @Test void avoidFalsePositiveWhenImportIsRebound() {
        Program p = analyze(HEADER+"QC=unknown\na=QC(1)\na.h(0)");
        assertTrue(p.circuits.isEmpty());
        assertTrue(p.operations.isEmpty());
    }

    @Test void unsupportedAndShortCircuit() {
        Program p = analyze(START+"False and q.h(0)\nTrue or q.z(1)\nq.x(*indices)");
        assertTrue(p.operations.isEmpty());
        assertEquals(State.UNSUPPORTED,p.calls.get(1).state());
    }

    @Test void boundedExpansion() {
        Program p = analyze(START+"while True:\n    q.x(0)");
        assertEquals(256,p.operations.size());
        assertEquals(State.UNSUPPORTED,p.diagnostics.get(0).state);
    }

    @Test void cycleInSuppliedModules() {
        Program p = analyzer.analyze(Map.of("a",new SourceDocument("a.py","import b"),
            "b",new SourceDocument("b.py","import a")));
        assertTrue(p.diagnostics.stream().anyMatch(d->d.reason.startsWith("Cyclic import")));
    }
}
