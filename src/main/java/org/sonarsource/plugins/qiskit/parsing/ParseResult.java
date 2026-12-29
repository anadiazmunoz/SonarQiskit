package org.sonarsource.plugins.qiskit.parsing;

import java.util.List;
import java.util.Optional;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument.Span;

/** Structural projection only. No ANTLR or scanner types cross this boundary. */
public final class ParseResult {
    public enum Kind { MODULE, IMPORT, FUNCTION, CALL, KEYWORD_ARGUMENT, IF, FOR, WHILE, STATEMENT,
        BLOCK, BIND_IMPORT, ASSIGN, NAME, ATTRIBUTE, LITERAL, EXPRESSION, ARGUMENT,
        INDEX, LIST, TUPLE, MAPPING, PARAMETER, ANNOTATION, RETURN, CLASS, WITH, CONTEXT, UNSUPPORTED }
    public enum Resolution { UNRESOLVED, NOT_APPLICABLE }
    public enum Problem { SYNTAX, LIMIT }

    public static final class Node {
        public final Kind kind;
        public final String value;

        public Node child(int i) { return children.get(i); }
        public Node last() { return child(children.size() - 1); }
        public final Span span;
        public final List<Node> children;
        public final Resolution resolution;

        Node(Kind kind, Span span, List<Node> children) {
            this(kind, span, "", children);
        }

        Node(Kind kind, Span span, String value, List<Node> children) {
            this.value = value;
            this.kind = kind;
            this.span = span;
            this.children = List.copyOf(children);
            this.resolution = kind == Kind.CALL || kind == Kind.IMPORT
                ? Resolution.UNRESOLVED : Resolution.NOT_APPLICABLE;
        }
    }

    public static final class Diagnostic {
        public final Problem problem;
        public final Span span;
        public final String message;

        Diagnostic(Problem problem, Span span, String message) {
            this.problem = problem;
            this.span = span;
            this.message = message;
        }
    }

    public final Optional<Node> root;
    public final List<Diagnostic> diagnostics;

    ParseResult(Node root, List<Diagnostic> diagnostics) {
        this.root = Optional.ofNullable(root);
        this.diagnostics = List.copyOf(diagnostics);
    }
}
