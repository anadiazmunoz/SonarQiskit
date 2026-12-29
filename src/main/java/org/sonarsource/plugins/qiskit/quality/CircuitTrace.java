package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Action.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Type.*;
import static org.sonarsource.plugins.qiskit.quality.AssessmentBuilder.site;

/** Per-construction elementary occurrences. Register aliases use the IR identity. */
final class CircuitTrace {
    static final int LIMIT = 10000;
    final Value circuit;
    final List<String> declared = new ArrayList<>(), classical = new ArrayList<>();
    final Set<String> namedAncillas = new LinkedHashSet<>();
    boolean designationKnown=true;
    final Set<String> ancillas = new LinkedHashSet<>();
    final List<Event> events = new ArrayList<>();
    final Map<Invocation,Boolean> existingClassical = new IdentityHashMap<>();
    boolean widthKnown, complete;
    private final Map<Invocation,Set<String>> decisions=new IdentityHashMap<>();
    private int resourceVisits;

    static final class Event {
        final Invocation call;
        List<Value> parameters;
        final String id, unit, instance;
        final List<String> q, writes;
        final Set<String> controls;
        Set<String> reads = Set.of();
        Invocation control;

        Event(Invocation call,String id,String unit,List<String> q,List<String> writes) {
            this.call = call;
            this.parameters=List.copyOf(call.parameters());
            this.id = id;
            this.unit = unit;
            this.instance = unit+"#"+call.caller;
            this.q = List.copyOf(q);
            this.writes = List.copyOf(writes);
            int k = controls(call.name);
            if (k>0 && k>=q.size()) throw new IllegalArgumentException("Invalid control arity");
            controls = Set.copyOf(q.subList(0,k));
        }

        boolean incorporation() { return call.action==APPEND || call.action==COMPOSE; }

        private static int controls(String gate) {
            switch (gate) {
                case "cx": case "cy": case "cz": case "ch": case "cs": case "csdg":
                case "csx": case "cp": case "crx": case "cry": case "crz": case "cu":
                case "cu1": case "cu3": case "cswap": case "fredkin": return 1;
                case "ccx": case "toffoli": case "rccx": return 2;
                case "c3x": case "rc3x": case "c3sx": return 3;
                case "c4x": return 4;
                default: return 0;
            }
        }
    }

    CircuitTrace(Value circuit,boolean inventory) {
        this.circuit = circuit;
        widthKnown = inventory && circuit.state==State.RESOLVED;
        if (widthKnown) {
            Set<Value> seen = new HashSet<>();
            for (Value r:circuit.members) {
                if (!r.register() || !seen.add(r) || r.number.isEmpty()
                    || r.number.getAsInt()>LIMIT-declared.size()-classical.size()) {
                    widthKnown=false;
                    break;
                }
                List<String> bits = new ArrayList<>();
                flatten(r,bits);
                if (r.type==ANCILLA) ancillas.addAll(bits);
                if (r.type==QUANTUM && r.registerLabel.isPresent()) {
                    Value label=r.registerLabel.get();
                    if (label.type!=LITERAL) designationKnown=false;
                    else if (Set.of("'ancilla'", "\"ancilla\"", "'ancillary'", "\"ancillary\"")
                            .contains(label.name.toLowerCase(Locale.ROOT))) {
                        namedAncillas.addAll(bits);
                        ancillas.addAll(bits);
                    }
                }
                (r.type==CLASSICAL ? classical : declared).addAll(bits);
            }
        }
        complete=widthKnown;
    }

    static void flatten(Value v,List<String> bits) {
        if (v.type==SEQUENCE) {
            for (Value m:v.members) flatten(m,bits);
        } else if (v.register() && v.number.isPresent()) {
            if (v.number.getAsInt()>LIMIT-bits.size()) throw new IllegalArgumentException("Register limit");
            for (int i=0;i<v.number.getAsInt();i++) bits.add(v.name+"["+i+"]");
        } else if (v.type==BIT || v.type==QUBIT) bits.add(v.name);
        else throw new IllegalArgumentException("Unresolved resource");
    }

    void add(Invocation op,AssessmentBuilder b) {
        try {
            expand(op,b);
        } catch (IllegalArgumentException ex) {
            complete=false;
            b.diagnostic("UNRESOLVED_OPERANDS",ex.getMessage(),op.site);
        }
    }

    private void expand(Invocation op,AssessmentBuilder b) {
        if (op.action==CONDITION) {
            if (op.name.equals("if_test") || op.name.equals("while_loop")) {
                if (op.positional.size()!=1 || op.positional.get(0).members.size()!=2)
                    throw new IllegalArgumentException("Unresolved decision");
                List<String> bits=new ArrayList<>();
                flatten(op.positional.get(0).members.get(0),bits);
                if (bits.isEmpty() || !classical.containsAll(bits)) throw new IllegalArgumentException("Unknown guard");
                decisions.put(op,Set.copyOf(bits));
                return;
            }
            if (!op.name.equals("c_if") || op.positional.size()!=2 || events.isEmpty())
                throw new IllegalArgumentException("Unsupported conditional");
            Event e=events.get(events.size()-1);
            if (e.control!=null || e.call.result().orElse(null)!=op.receiver.orElse(null))
                throw new IllegalArgumentException("Ambiguous condition");
            List<String> bits=new ArrayList<>();
            flatten(op.positional.get(0),bits);
            if (bits.isEmpty() || !classical.containsAll(bits)) throw new IllegalArgumentException("Unknown classical read");
            for (int i=events.size()-1;i>=0 && events.get(i).call==e.call;i--) {
                events.get(i).reads=Set.copyOf(bits);
                events.get(i).control=op;
            }
            return;
        }
        if (op.action==ENCAPSULATE || op.action==TRANSFORM) return;
        List<String> q=new ArrayList<>(), c=new ArrayList<>();
        for (Value v:op.operands()) {
            Value first = v.type==SEQUENCE && !v.members.isEmpty() ? v.members.get(0) : v;
            flatten(v,first.type==BIT || first.type==CLASSICAL ? c : q);
        }
        if (op.action==BARRIER && q.isEmpty()) q.addAll(declared);
        if (op.name.equals("measure_all")) {
            existingClassical.put(op,!classical.isEmpty());
            Value add=op.keywords.get("add_bits");
            Value inplace=op.keywords.get("inplace");
            if (inplace!=null && (inplace.type!=INTEGER || inplace.number.getAsInt()==0))
                throw new IllegalArgumentException("Unresolved measure_all copy");
            if (!op.positional.isEmpty() || add!=null && add.type!=INTEGER)
                throw new IllegalArgumentException("Ambiguous measure_all");
            q.addAll(declared);
            if (add==null || add.number.getAsInt()!=0) {
                for (int i=0;i<q.size();i++) c.add("auto:"+events.size()+":"+i);
                classical.addAll(c);
            } else c.addAll(classical.subList(0,Math.min(q.size(),classical.size())));
        }
        if (op.action==GATE && !validArity(op,q.size()))
            throw new IllegalArgumentException("Unsupported gate arity or multi-operand broadcast");
        if (op.action==APPEND || op.action==COMPOSE) {
            // The local incorporation is known. Its internal instructions are not inferred.
            if (q.isEmpty()) q.addAll(declared);
        } else if (q.isEmpty() && op.action!=BARRIER) throw new IllegalArgumentException("Missing operands");
        if (op.action==MEASURE && q.size()!=c.size()) throw new IllegalArgumentException("Measurement mapping");
        if (new HashSet<>(q).size()!=q.size()) throw new IllegalArgumentException("Repeated operand");
        String unit = b.owners.get(op.site)+"|"+site(circuit.origin);
        boolean broadcast = op.action==MEASURE || op.action==RESET ||
            op.action==GATE && op.operands().size()==1 && q.size()>1;
        if (broadcast) {
            for (int i=0;i<q.size();i++)
                emit(op,unit,List.of(q.get(i)),c.isEmpty()?List.of():List.of(c.get(i)));
        } else emit(op,unit,q,c);
    }

    private static boolean validArity(Invocation op,int size) {
        switch (op.name) {
            case "ccx": case "toffoli": case "rccx": case "cswap": case "fredkin": return size==3;
            case "c3x": case "rc3x": case "c3sx": return size==4;
            case "c4x": return size==5;
            case "dcx": case "ecr": case "swap": case "iswap":
            case "rxx": case "ryy": case "rzz": case "rzx": return size==2;
            default: return Event.controls(op.name)>0 ? size==2 && op.operands().size()==2
                : op.operands().size()==1;
        }
    }

    private void emit(Invocation op,String unit,List<String> q,List<String> c) {
        if (events.size()>=LIMIT) throw new IllegalArgumentException("Occurrence limit");
        resourceVisits+=q.size()+c.size();
        if (resourceVisits>100000) throw new IllegalArgumentException("Resource visit limit");
        Event e=new Event(op,circuit.name+":"+events.size(),unit,q,c);
        if (op.decision().isPresent()) {
            e.control=op.decision().get();
            e.reads=decisions.get(e.control);
            if (e.reads==null) throw new IllegalArgumentException("Unknown control region");
        }
        events.add(e);
    }

    StructuralMetrics.Circuit structural() {
        List<StructuralMetrics.Operation> ops = new ArrayList<>();
        for (Event e:events) {
            StructuralMetrics.Kind k = e.call.action==GATE ? StructuralMetrics.Kind.UNITARY :
                e.call.action==BARRIER ? StructuralMetrics.Kind.BARRIER : StructuralMetrics.Kind.NONUNITARY;
            ops.add(new StructuralMetrics.Operation(k,e.q));
        }
        return new StructuralMetrics.Circuit(Set.copyOf(declared),ancillas,ops,widthKnown,widthKnown,
            complete && events.stream().noneMatch(Event::incorporation));
    }
}
