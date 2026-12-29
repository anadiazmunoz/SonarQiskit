package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
/** Prototype over resolved, ordered local operation sequences. */
public final class DuplicationMetrics {
    public static final class Op {
        public final String id,site,type,condition;
        public final List<String> q,c,params;
        public final boolean eligible;
        public Op(String id,String site,String type,String condition,List<String> q,List<String> c,List<String> params,boolean eligible) {
            this.id=Objects.requireNonNull(id);
            this.site=Objects.requireNonNull(site);
            this.type=Objects.requireNonNull(type);
            this.condition=Objects.requireNonNull(condition);
            this.q=List.copyOf(q);
            this.c=List.copyOf(c);
            this.params=List.copyOf(params);
            this.eligible=eligible;
        }
    }
    public static final class Counts {
        public final long windows,duplicated,covered,operations;
        public final boolean complete;
        Counts(long w,long d,long c,long o,boolean complete) {
            windows=w;
            duplicated=d;
            covered=c;
            operations=o;
            this.complete=complete;
        }
    }
    private static final class Window {
        final List<Op> ops;
        final Set<String> sites=new HashSet<>(),ids=new HashSet<>();
        Window(List<Op> o) {
            ops=List.copyOf(o);
            for(Op x:o) {
                sites.add(x.site);
                ids.add(x.id);
            }
        }
    }
    private static List<Object> key(Window w) {
        return PatternNormalizer.key(w.ops,true);
    }
    /** Each segment belongs to one unit and one construction; barriers, decisions and incorporations split segments. Incorporations are counted separately. Parameters and conditions must already be canonicalized. */
    public static Counts measure(List<List<Op>> segments,long incorporations,boolean complete) {
        return measure(segments,incorporations,complete,null);
    }

    // Only publish windows after the complete bounded search has succeeded.
    static Counts measure(List<List<Op>> segments,long incorporations,boolean complete,
                          Map<List<Op>,Boolean> matches) {
        return measure(segments,incorporations,complete,matches,new HashMap<>());
    }

    static Counts measure(List<List<Op>> segments,long incorporations,boolean complete,
                          Map<List<Op>,Boolean> matches, Map<String,String> partner) {
        Map<List<Op>,Boolean> evidence = new LinkedHashMap<>();
        if(incorporations<0)throw new IllegalArgumentException("incorporations");
        if(!complete)return new Counts(0,0,0,0,false);
        Set<String> ids=new HashSet<>(),covered=new HashSet<>();
        Map<List<Object>,List<Window>> groups=new HashMap<>();
        long total=incorporations,w=0,d=0;
        for(List<Op> segment:segments) {
            List<Op> run=new ArrayList<>();
            for(Op o:segment) {
                if(!ids.add(o.id))throw new IllegalArgumentException("duplicate occurrence");
                total=Math.addExact(total,1);
                if(!o.eligible) {
                    run.clear();
                    continue;
                }
                if(!run.isEmpty()&&!run.get(run.size()-1).condition.equals(o.condition))run.clear();
                run.add(o);
                if(run.size()>3)run.remove(0);
                if(run.size()==3) {
                    if(++w>10000)return new Counts(0,0,0,0,false);
                    Window win=new Window(run);
                    if(matches!=null) evidence.put(win.ops,false);
                    groups.computeIfAbsent(key(win),k->new ArrayList<>()).add(win);
                }
            }
        }
        long comparisons=0;
        for(List<Window> group:groups.values()) {
            boolean[] matched=new boolean[group.size()];
            for(int i=0;i<group.size();i++)for(int j=i+1;j<group.size();j++) {
                if(++comparisons>2000000)return new Counts(0,0,0,0,false);
                Window a=group.get(i),b=group.get(j);
                if(Collections.disjoint(a.ids,b.ids)&&Collections.disjoint(a.sites,b.sites)) {
                    matched[i]=matched[j]=true;
                    partner.putIfAbsent(a.ops.get(0).id,b.ops.get(0).id);
                    partner.putIfAbsent(b.ops.get(0).id,a.ops.get(0).id);
                }
            }
            for(int i=0;i<group.size();i++)if(matched[i]) {
                if(matches!=null) evidence.put(group.get(i).ops,true);
                d++;
                covered.addAll(group.get(i).ids);
            }
        }
        if(matches!=null) matches.putAll(evidence);
        return new Counts(w,d,covered.size(),total,true);
    }
    public static Counts aggregate(List<Counts> counts) {
        long w=0,d=0,c=0,o=0;
        for(Counts x:counts) {
            if(!x.complete)return new Counts(0,0,0,0,false);
            w=Math.addExact(w,x.windows);
            d=Math.addExact(d,x.duplicated);
            c=Math.addExact(c,x.covered);
            o=Math.addExact(o,x.operations);
        }
        return new Counts(w,d,c,o,true);
    }
}
