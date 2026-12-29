package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
/** Bounded path oracle for resolved structural alternatives, not a Python parser. */
public final class Observability {
    public interface Step {
    }
    public enum Kind {
        MEASURE, OPERATION, BARRIER
    }
    public static final class Op implements Step {
        final String id;
        final Kind kind;
        final Set<String> qubits, reads,writes;
        final boolean unconditional;
        public Op(String id,Kind kind,Set<String> q,Set<String> r,Set<String> w,boolean unconditional) {
            this.id=Objects.requireNonNull(id);
            this.kind=Objects.requireNonNull(kind);
            qubits=Set.copyOf(q);
            reads=Set.copyOf(r);
            writes=Set.copyOf(w);
            this.unconditional=unconditional;
            if(id.isBlank() || (kind==Kind.MEASURE&&(q.size()!=1||w.size()!=1)) || (kind==Kind.BARRIER&&(!r.isEmpty()||!w.isEmpty())))throw new IllegalArgumentException("invalid event");
        }
    }
    public static final class Choice implements Step {
        final List<List<Step>> branches;
        public Choice(List<List<Step>> branches) {
            List<List<Step>> b=new ArrayList<>();
            for(List<Step> s:branches)b.add(List.copyOf(s));
            if(b.size()<2)throw new IllegalArgumentException("explicit alternatives required");
            this.branches=List.copyOf(b);
        }
    }
    public static final class Result {
        public final Set<String> used,retained,intermediate,postMeasurement;
        Result(Set<String> u,Set<String> r,Set<String> i,Set<String> p) {
            used=Set.copyOf(u);
            retained=Set.copyOf(r);
            intermediate=Set.copyOf(i);
            postMeasurement=Set.copyOf(p);
        }
    }
    static final class State {
        final Map<String,Op> last=new HashMap<>(), current=new HashMap<>();
        boolean measured;
        State copy() {
            State s=new State();
            s.last.putAll(last);
            s.current.putAll(current);
            s.measured=measured;
            return s;
        }
    }
    private final Set<String> used=new HashSet<>(),intermediate=new HashSet<>(),post=new HashSet<>();
    private final Map<String,Op> ids=new HashMap<>();
    private long visits;
    private void validate(List<Step> seq,int depth) {
        if(depth>128)throw new IllegalArgumentException("nesting limit");
        for(Step s:seq) {
            if(s instanceof Op) {
                Op o=(Op)s;
                if(ids.putIfAbsent(o.id,o)!=null)throw new IllegalArgumentException("duplicate occurrence ID");
            }
            else if(s instanceof Choice) {
                for(List<Step> b:((Choice)s).branches)validate(b,depth+1);
            }
            else throw new IllegalArgumentException("unsupported step");
        }
    }
    private List<State> walk(List<Step> seq,List<State> states) {
        for(Step step:seq) {
            List<State> next=new ArrayList<>();
            for(State s:states) {
                if(++visits>1000000)throw new IllegalArgumentException("analysis limit");
                if(step instanceof Choice) {
                    for(List<Step> b:((Choice)step).branches) {
                        next.addAll(walk(b,List.of(s.copy())));
                        if(next.size()>4096)throw new IllegalArgumentException("path limit");
                    }
                }
                else {
                    Op o=(Op)step;
                    if(o.kind!=Kind.BARRIER) {
                        used.addAll(o.qubits);
                        if(s.measured&&o.kind==Kind.OPERATION)post.add(o.id);
                        for(String q:o.qubits) {
                            Op prev=s.last.put(q,o);
                            if(prev!=null&&prev.kind==Kind.MEASURE)intermediate.add(prev.id);
                        }
                        if(!o.qubits.isEmpty())for(String c:o.reads) {
                            Op prev=s.current.get(c);
                            if(prev!=null)intermediate.add(prev.id);
                        }
                        for(String c:o.writes)s.current.remove(c);
                        if(o.kind==Kind.MEASURE) {
                            s.measured=true;
                            for(String c:o.writes)s.current.put(c,o);
                        }
                    }
                    next.add(s);
                }
            }
            states=next;
        }
        return states;
    }
    public static Result measure(List<Step> seq) {
        Observability a=new Observability();
        a.validate(seq,0);
        List<State> paths=a.walk(seq,List.of(new State()));
        Set<String> retained=new HashSet<>(a.used);
        for(State s:paths) {
            Set<String> good=new HashSet<>();
            s.last.forEach((q,o)-> {
                if(o.kind==Kind.MEASURE&&o.unconditional&&s.current.containsValue(o))good.add(q);
            }
            );
            retained.retainAll(good);
        }
        return new Result(a.used,retained,a.intermediate,a.post);
    }
}
