package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
/** Structured resolved flow. Dynamic loops represented by body and empty alternative. */
public final class FlowMetrics {
    public interface Step {
    }
    public static final class Instruction implements Step {
        final DependencyMetrics.Op op;
        public Instruction(DependencyMetrics.Op o) {
            op=Objects.requireNonNull(o);
        }
    }
    public static final class Decision implements Step {
        final Set<String> reads;
        final List<List<Step>> branches;
        public Decision(Set<String> reads,List<List<Step>> branches) {
            this.reads=Set.copyOf(reads);
            List<List<Step>> b=new ArrayList<>();
            for(List<Step> x:branches)b.add(List.copyOf(x));
            if(b.size()<2)throw new IllegalArgumentException("explicit alternatives required");
            this.branches=List.copyOf(b);
        }
    }
    static final class State {
        final Map<String,Integer> q=new HashMap<>(),r=new HashMap<>(),w=new HashMap<>();
        final Map<String,Set<Integer>> last=new HashMap<>();
        final Set<Integer> pending=new HashSet<>();
        int floor;
        State copy() {
            State s=new State();
            s.q.putAll(q);
            s.r.putAll(r);
            s.w.putAll(w);
            last.forEach((k,v)->s.last.put(k,new HashSet<>(v)));
            s.pending.addAll(pending);
            s.floor=floor;
            return s;
        }
        void merge(State s) {
            s.q.forEach((k,v)->q.merge(k,v,Math::max));
            s.r.forEach((k,v)->r.merge(k,v,Math::max));
            s.w.forEach((k,v)->w.merge(k,v,Math::max));
            s.last.forEach((k,v)->last.computeIfAbsent(k,z->new HashSet<>()).addAll(v));
            pending.addAll(s.pending);
            floor=Math.max(floor,s.floor);
        }
    }
    public static final class Result {
        public final DependencyMetrics.Result metrics;
        public final Set<Long> edges;
        public final long parallelLayers;
        Result(DependencyMetrics.Result m,Set<Long> e,long parallelLayers) {
            this.parallelLayers=parallelLayers;
            metrics=m;
            edges=Set.copyOf(e);
        }
    }
    private final Set<Long> edges=new HashSet<>();
    private final Set<String> controls=new HashSet<>();
    private int nodes,depth,steps;
    private final Map<Integer,Integer> layers=new HashMap<>();
    private int node(State s,Set<String> resources) {
        if(nodes>=100000)throw new IllegalArgumentException("node limit");
        int id=nodes++;
        Set<Integer> pred=new HashSet<>(s.pending);
        s.pending.clear();
        for(String k:resources) {
            pred.addAll(s.last.getOrDefault(k,Set.of()));
            s.last.put(k,Set.of(id));
        }
        for(int p:pred) {
            edges.add(((long)p<<32)|(id&0xffffffffL));
            if(edges.size()>1000000)throw new IllegalArgumentException("edge limit");
        }
        return id;
    }
    private State walk(List<Step> seq,State s,int nesting) {
        if(nesting>128)throw new IllegalArgumentException("nesting limit");
        for(Step step:seq) {
            if(++steps>100000)throw new IllegalArgumentException("step limit");
            if(step instanceof Instruction) {
                DependencyMetrics.Op o=((Instruction)step).op;
                int t=s.floor;
                Set<String> keys=new HashSet<>();
                for(String q:o.q) {
                    t=Math.max(t,s.q.getOrDefault(q,0));
                    keys.add("q:"+q);
                }
                for(String c:o.r) {
                    t=Math.max(t,s.w.getOrDefault(c,0));
                    keys.add("c:"+c);
                }
                for(String c:o.w) {
                    t=Math.max(t,Math.max(s.w.getOrDefault(c,0),s.r.getOrDefault(c,0)));
                    keys.add("c:"+c);
                }
                if(o.kind==DependencyMetrics.Kind.GATE) {
                    t=Math.addExact(t,1);
                    depth=Math.max(depth,t);
                    layers.merge(t,1,Integer::sum);
                }
                for(String q:o.q)s.q.put(q,t);
                for(String c:o.r)s.r.merge(c,t,Math::max);
                for(String c:o.w) {
                    s.w.put(c,t);
                    s.r.remove(c);
                }
                if(o.kind!=DependencyMetrics.Kind.BARRIER) {
                    node(s,keys);
                    controls.addAll(o.controls);
                }
            }
            else if(step instanceof Decision) {
                Decision d=(Decision)step;
                Set<String> keys=new HashSet<>();
                int t=s.floor;
                for(String c:d.reads) {
                    keys.add("c:"+c);
                    t=Math.max(t,s.w.getOrDefault(c,0));
                }
                for(String c:d.reads)s.r.merge(c,t,Math::max);
                int id=node(s,keys);
                int oldFloor=s.floor;
                State merged=new State();
                for(List<Step> branch:d.branches) {
                    State b=s.copy();
                    b.pending.add(id);
                    b.floor=t;
                    State end=walk(branch,b,nesting+1);
                    end.floor=oldFloor;
                    merged.merge(end);
                }
                s=merged;
            }
            else throw new IllegalArgumentException("unsupported step");
        }
        return s;
    }
    public static Result measure(List<Step> seq) {
        FlowMetrics f=new FlowMetrics();
        f.walk(List.copyOf(seq),new State(),0);
        int[] p=new int[f.nodes];
        for(int i=0;i<p.length;i++)p[i]=i;
        int components=p.length;
        for(long e:f.edges) {
            int a=DependencyMetrics.root(p,(int)(e>>>32)),b=DependencyMetrics.root(p,(int)e);
            if(a!=b) {
                p[a]=b;
                components--;
            }
        }
        return new Result(new DependencyMetrics.Result(f.depth,f.nodes,f.edges.size(),components,f.controls.size()),f.edges,
            f.layers.values().stream().filter(n->n>1).count());
    }
}
