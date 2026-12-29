package org.sonarsource.plugins.qiskit.semantic;

import java.util.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Node;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument.Span;

/** Per-analysis identities. A source site can produce many occurrences. */
public final class Program {
    public enum State { RESOLVED, PARTIAL, UNKNOWN, UNSUPPORTED, ERROR }
    public enum Type {
        MODULE, IMPORT, BOUND_METHOD, FUNCTION, CLASS, INSTANCE, INTEGER, LITERAL, SYMBOL, SEQUENCE, MAPPING, RANGE,
        CIRCUIT, QUANTUM, CLASSICAL, ANCILLA, QUBIT, BIT, INSTRUCTION, BACKEND, UNKNOWN
    }
    public enum Action {
        CONSTRUCT, GATE, MEASURE, INITIALIZE, RESET, BARRIER, COMPOSE, APPEND, ENCAPSULATE,
        TRANSFORM, TRANSPILE, CONFIGURE, EXECUTE, CONDITION, OTHER
    }

    public static final class Module {
        public final String name;
        public final SourceDocument source;
        public final ParseResult syntax;
        public final Map<String,Value> symbols;
        Module(String name, SourceDocument source, ParseResult syntax, Map<String,Value> symbols) {
            this.name = name;
            this.source = source;
            this.syntax = syntax;
            this.symbols = Collections.unmodifiableMap(symbols);
        }
    }

    /** Registers carry optional sizes. Bits refer to their owning register by identity.
     * Circuit members are registers. Instruction and transformed values retain their source. */
    public static final class Value {
        public final Type type;
        public final State state;
        public final String name;
        public final Node origin;
        public final OptionalInt number;
        public final List<Value> members;
        public final Optional<Value> registerLabel;

        Value(Type type, State state, String name, Node origin, Integer number, List<Value> members) {
            this(type,state,name,origin,number,members,null);
        }

        Value(Type type, State state, String name, Node origin, Integer number, List<Value> members, Value label) {
            registerLabel=Optional.ofNullable(label);
            this.type = type;
            this.state = state;
            this.name = name;
            this.origin = origin;
            this.number = number == null ? OptionalInt.empty() : OptionalInt.of(number);
            this.members = List.copyOf(members);
        }

        public boolean register() {
            return type == Type.QUANTUM || type == Type.CLASSICAL || type == Type.ANCILLA;
        }
    }

    public static final class Binding {
        public final String scope, name;
        public final Node site;
        public final Value value;
        Binding(String scope, String name, Node site, Value value) {
            this.scope = scope;
            this.name = name;
            this.site = site;
            this.value = value;
        }
    }

    /** A call edge, including its lexical definition, actuals and dynamic expansion path. */
    public static final class Invocation {
        public final Node site;
        public final String caller, name;
        public final Optional<Value> receiver, definition;
        public final List<Value> positional;
        public final Map<String,Value> keywords;
        public final List<Node> path;
        public final Action action;
        final List<Value> operands = new ArrayList<>(), parameters = new ArrayList<>();
        public List<Value> operands() { return Collections.unmodifiableList(operands); }
        public List<Value> parameters() { return Collections.unmodifiableList(parameters); }
        private Invocation decision;
        private boolean alternative;
        public Optional<Invocation> decision() { return Optional.ofNullable(decision); }
        public boolean alternative() { return alternative; }
        void guard(Invocation control, boolean other) {
            decision = control;
            alternative = other;
        }
        private Value result;
        private State state;

        Invocation(Node site, String caller, String name, Value receiver, Value definition,
                   List<Value> args, Map<String,Value> keywords, List<Node> path, Action action) {
            this.site = site;
            this.caller = caller;
            this.name = name;
            this.receiver = Optional.ofNullable(receiver);
            this.definition = Optional.ofNullable(definition);
            this.positional = List.copyOf(args);
            this.keywords = Map.copyOf(keywords);
            this.path = List.copyOf(path);
            this.action = action;
        }

        void finish(Value value, State status) { result = value; state = status; }
        public Optional<Value> result() { return Optional.ofNullable(result); }
        public State state() { return state == null ? State.PARTIAL : state; }
    }

    public static final class Issue {
        public final State state;
        public final Span span;
        public final String reason;
        Issue(State state, Span span, String reason) {
            this.state = state;
            this.span = span;
            this.reason = reason;
        }
    }

    /** Lexical candidates only. A call in a dormant body has no inferred occurrences. */
    public static final class Unit {
        public final Node definition;
        public final Optional<Node> parent;
        public final List<Node> calls;
        public final List<Node> operationSites;

        Unit(Node definition, Node parent, List<Node> sites, Set<Node> observed) {
            this.definition = definition;
            this.parent = Optional.ofNullable(parent);
            this.calls = List.copyOf(sites);
            List<Node> ops = new ArrayList<>();
            for (Node site : sites) if (observed.contains(site)) ops.add(site);
            this.operationSites = List.copyOf(ops);
        }
    }

    public final List<Unit> units;
    public final Map<String,Module> modules;
    public final List<Node> definitions, originalCalls, controls;
    public final List<Binding> bindings;
    public final List<Value> circuits, registers;
    public final List<Invocation> calls, operations;
    public final List<Issue> diagnostics;

    Program(Builder b) {
        Set<Node> observed = new HashSet<>();
        for (Invocation op : b.operations) observed.add(op.site);
        List<Unit> candidates = new ArrayList<>();
        b.sites.forEach((node, sites) -> candidates.add(new Unit(node,b.parents.get(node),sites,observed)));
        units = List.copyOf(candidates);
        modules = Collections.unmodifiableMap(new LinkedHashMap<>(b.modules));
        definitions = List.copyOf(b.definitions);
        originalCalls = List.copyOf(b.originalCalls);
        controls = List.copyOf(b.controls);
        bindings = List.copyOf(b.bindings);
        circuits = List.copyOf(b.circuits);
        registers = List.copyOf(b.registers);
        calls = List.copyOf(b.calls);
        operations = List.copyOf(b.operations);
        diagnostics = List.copyOf(b.diagnostics);
    }

    static final class Builder {
        final Map<Node,List<Node>> sites = new LinkedHashMap<>();
        final Map<Node,Node> parents = new HashMap<>();
        final Map<String,Module> modules = new LinkedHashMap<>();
        final List<Node> definitions = new ArrayList<>(), originalCalls = new ArrayList<>(), controls = new ArrayList<>();
        final List<Binding> bindings = new ArrayList<>();
        final List<Value> circuits = new ArrayList<>(), registers = new ArrayList<>();
        final List<Invocation> calls = new ArrayList<>(), operations = new ArrayList<>();
        final List<Issue> diagnostics = new ArrayList<>();
    }
}
