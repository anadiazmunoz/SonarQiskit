package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
/** Resolved, straight-line effective instructions only. Resource IDs must be canonical. */
public final class DependencyMetrics {
    public enum Kind {
        GATE, NONUNITARY, BARRIER
    }
    public static final class Op {
        final Kind kind;
        final Set<String> q,r,w,controls;
        public Op(Kind k, Set<String> q, Set<String> r, Set<String> w, Set<String> c) {
            kind=Objects.requireNonNull(k);
            this.q=Set.copyOf(q);
            this.r=Set.copyOf(r);
            this.w=Set.copyOf(w);
            controls=Set.copyOf(c);
            if(!this.q.containsAll(controls)|| (k!=Kind.GATE&&!controls.isEmpty()) || (k==Kind.GATE&&q.isEmpty()) || (k==Kind.BARRIER&&(!r.isEmpty()||!w.isEmpty()))) throw new IllegalArgumentException("invalid operation");
        }
    }
    public static final class Result {
        public final int depth,nodes,edges,components,controls;
        public final long index;
        Result(int d,int n,int e,int p,int c) {
            depth=d;
            nodes=n;
            edges=e;
            components=p;
            controls=c;
            index=(long)e-n+2L*p+c;
        }
    }
    static int get(Map<String,Integer> m,String s) {
        return m.getOrDefault(s,0);
    }
    static int root(int[] p,int i) {
        while(p[i]!=i) {
            p[i]=p[p[i]];
            i=p[i];
        }
        return i;
    }
    public static Result measure(List<Op> ops) {
        Map<String,Integer> qtime=new HashMap<>(), write=new HashMap<>(), read=new HashMap<>(), last=new HashMap<>();
        Set<String> controls=new HashSet<>();
        int[] parent=new int[ops.size()];
        int n=0,e=0,d=0,p=0;
        for(Op o:ops) {
            int t=0;
            for(String q:o.q)t=Math.max(t,get(qtime,q));
            for(String c:o.r)t=Math.max(t,get(write,c));
            for(String c:o.w)t=Math.max(t,Math.max(get(write,c),get(read,c)));
            if(o.kind==Kind.GATE) {
                t=Math.addExact(t,1);
                d=Math.max(d,t);
            }
            for(String q:o.q)qtime.put(q,t);
            for(String c:o.r)read.merge(c,t,Math::max);
            for(String c:o.w) {
                write.put(c,t);
                read.remove(c);
            }
            if(o.kind==Kind.BARRIER)continue;
            parent[n]=n;
            p++;
            Set<Integer> predecessors=new HashSet<>();
            Set<String> resources=new HashSet<>();
            for(String q:o.q)resources.add("q:"+q);
            for(String c:o.r)resources.add("c:"+c);
            for(String c:o.w)resources.add("c:"+c);
            for(String s:resources) {
                Integer prev=last.put(s,n);
                if(prev!=null)predecessors.add(prev);
            }
            e=Math.addExact(e,predecessors.size());
            for(int prev:predecessors) {
                int a=root(parent,prev),b=root(parent,n);
                if(a!=b) {
                    parent[a]=b;
                    p--;
                }
            }
            controls.addAll(o.controls);
            n++;
        }
        return new Result(d,n,e,p,controls.size());
    }
}
