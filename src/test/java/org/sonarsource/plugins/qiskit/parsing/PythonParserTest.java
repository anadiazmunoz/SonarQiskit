package org.sonarsource.plugins.qiskit.parsing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.*;
import static org.junit.jupiter.api.Assertions.*;

class PythonParserTest {
    private final PythonParser parser = new PythonParser();

    private Node parse(SourceDocument source) {
        ParseResult result = parser.parse(source);
        assertTrue(result.diagnostics.isEmpty(), () -> source.id + " line "
            + result.diagnostics.get(0).span.line + " " + result.diagnostics.get(0).message);
        return result.root.orElseThrow();
    }

    private static Stream<Node> walk(Node root) {
        return Stream.concat(Stream.of(root), root.children.stream().flatMap(PythonParserTest::walk));
    }

    private static List<Node> find(Node node, Kind kind) {
        return walk(node).filter(n -> n.kind == kind).collect(Collectors.toList());
    }

    @TestFactory Stream<DynamicTest> historicalFiles() {
        return Stream.of("Bernstein-Vazirani", "Deutsch-Jozsa", "Grover", "Phase-Estimation",
            "Shor", "Simon", "TSP", "Teleportation").map(name -> DynamicTest.dynamicTest(name, () -> {
                Path path = Path.of("examples", name + "_Qiskit.py");
                var doc = new SourceDocument(path.toString(), Files.readString(path));
                Node module = parse(doc);
                assertEquals(doc.text, doc.slice(module.span));
                assertFalse(find(module, Kind.IMPORT).isEmpty());
                assertTrue(find(module, Kind.CALL).stream().anyMatch(n -> doc.slice(n.span).startsWith("QuantumCircuit(")));
                walk(module).forEach(n -> assertEquals(doc.id, n.span.sourceId));
            }));
    }

    @Test void aliasesAndUnknownReceiver() {
        var doc = new SourceDocument("alias.py", "import qiskit as qk\nfrom qiskit import QuantumCircuit as QC\nx = QC(2)");
        Node tree = parse(doc);
        assertEquals(2, find(tree, Kind.IMPORT).size());
        Node call = find(tree, Kind.CALL).get(0);
        assertEquals("QC(2)", doc.slice(call.span));
        assertEquals(Resolution.UNRESOLVED, call.resolution);
    }

    @Test void multilineAndNamedArguments() {
        var doc = new SourceDocument("args.py", "qc.cx(\r\n  a, # ignored\r\n  target=b,\r\n)");
        Node call = find(parse(doc), Kind.CALL).get(0);
        assertEquals(doc.text, doc.slice(call.span));
        assertEquals("target=b", doc.slice(find(call, Kind.KEYWORD_ARGUMENT).get(0).span));
    }

    @Test void stringsCommentsUnicodeAndSemicolons() {
        var doc = new SourceDocument("calls.py", "# qc.z(4)\n'🚀 qc.x(0)'; qc.h(1); qc.h(2) # qc.x(1)");
        List<Node> calls = find(parse(doc), Kind.CALL);
        assertEquals(2, calls.size());
        assertEquals(2, calls.get(0).span.line);
        assertEquals(13, calls.get(0).span.column);
        assertEquals("qc.h(1)", doc.slice(calls.get(0).span));
        assertEquals("qc.h(2)", doc.slice(calls.get(1).span));
    }

    @Test void localAndNestedFunctions() {
        var doc = new SourceDocument("functions.py", "def outer(q):\n    def inner(x):\n        x.h(0)\n"
            + "    # comment\n    inner(q)\n\nouter(qc)");
        Node tree = parse(doc);
        var functions = find(tree, Kind.FUNCTION);
        assertEquals(2, functions.size());
        assertEquals(2, find(functions.get(0), Kind.CALL).size());
        assertEquals(1, find(functions.get(1), Kind.CALL).size());
        assertEquals(3, find(tree, Kind.CALL).size());
    }

    @Test void controlFlowIsNotExecuted() {
        var doc = new SourceDocument("flow.py", "for i in range(4):\n    if i:\n        qc.x(i)\n"
            + "    else:\n        qc.z(i)\nwhile True:\n    unknown()\n");
        Node root = parse(doc);
        for (Kind k : List.of(Kind.FOR, Kind.IF, Kind.WHILE)) assertEquals(1, find(root, k).size());
        assertEquals(4, find(root, Kind.CALL).size());
    }

    @Test void chainedAndNestedCalls() {
        var doc = new SourceDocument("chain.py", "qc.x(f(0)).c_if(c, 1)");
        var calls = find(parse(doc), Kind.CALL);
        assertEquals(3, calls.size());
        assertEquals("qc.x(f(0))", doc.slice(calls.get(1).span));
        assertEquals("f(0)", doc.slice(calls.get(2).span));
    }

    private Diagnostic reject(String text, Problem problem) {
        ParseResult result = parser.parse(new SourceDocument("bad.py", text));
        assertTrue(result.root.isEmpty());
        assertEquals(1, result.diagnostics.size());
        Diagnostic d = result.diagnostics.get(0);
        assertEquals(problem, d.problem);
        assertEquals("bad.py", d.span.sourceId);
        return d;
    }

    @Test void invalidSyntaxAndIndentation() {
        assertEquals(2, reject("x=1\nif x\n    pass", Problem.SYNTAX).span.line);
        reject("qc.h(", Problem.SYNTAX);
        reject("if ok:\n    a()\n  b()", Problem.SYNTAX);
        reject("s = 'unfinished", Problem.SYNTAX);
        parse(new SourceDocument("next.py", "pass"));
    }

    @Test void sizeBound() {
        reject(" ".repeat(PythonParser.MAX_CHARS + 1), Problem.LIMIT);
    }

    @Test void depthBound() {
        reject("(".repeat(80) + "0" + ")".repeat(80), Problem.LIMIT);
    }

    @Test void longChainBound() {
        reject("obj" + ".f()".repeat(300), Problem.LIMIT);
    }

    @Test void acceptsPatternMatchingSubset() {
        parse(new SourceDocument("match.py", "match n:\n    case 1:\n        qc.x(0)"));
    }

    @Test void tokenBound() {
        reject("pass\n".repeat(26000), Problem.LIMIT);
    }
}
