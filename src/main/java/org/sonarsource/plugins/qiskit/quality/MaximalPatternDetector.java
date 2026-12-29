package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
/** Bounded prototype, one resolved construction per invocation. */
public final class MaximalPatternDetector {
    public static final class Occurrence {
        public final int segment,start,end;
        public final List<Object> exact;
        Occurrence(int s,int a,int b,List<Object> e) {
            segment=s;
            start=a;
            end=b;
            exact=e;
        }
        boolean disjoint(Occurrence o) {
            return segment!=o.segment||end<=o.start||o.end<=start;
        }
        boolean inside(Occurrence o) {
            return segment==o.segment&&start>=o.start&&end<=o.end;
        }
    }
    public static final class Candidate {
        public final List<Occurrence> occurrences;
        Candidate(List<Occurrence> o) {
            occurrences=List.copyOf(o);
        }
    }
    public static final class Result {
        public final boolean complete;
        public final List<Candidate> candidates;
        public final Map<Candidate,Candidate> excluded;
        Result(boolean c,List<Candidate> a) { this(c,a,Map.of()); }
        Result(boolean c,List<Candidate> a,Map<Candidate,Candidate> omissions) {
            excluded=Collections.unmodifiableMap(new LinkedHashMap<>(omissions));
            complete=c;
            candidates=List.copyOf(a);
        }
    }
    public static Result detect(List<List<DuplicationMetrics.Op>> segments,boolean complete) {
        if(!complete)return new Result(false,List.of());
        Map<List<Object>,List<Occurrence>> groups=new LinkedHashMap<>();
        Set<String> ids=new HashSet<>();
        long budget=0,comparisons=0;
        for(int s=0;s<segments.size();s++) {
            List<DuplicationMetrics.Op> ops=segments.get(s);
            for(var o:ops)if(!ids.add(o.id))throw new IllegalArgumentException("duplicate occurrence");
            for(int a=0;a<ops.size();a++) {
                if(!ops.get(a).eligible)continue;
                for(int b=a+1;b<=ops.size();b++) {
                    var last=ops.get(b-1);
                    if(!last.eligible||!last.condition.equals(ops.get(a).condition))break;
                    budget+=b-a;
                    if(budget>200000)return new Result(false,List.of());
                    var slice=ops.subList(a,b);
                    groups.computeIfAbsent(PatternNormalizer.reuseShape(slice),k->new ArrayList<>()).add(new Occurrence(s,a,b,PatternNormalizer.key(slice,false)));
                }
            }
        }
        List<Candidate> candidates=new ArrayList<>();
        for(var group:groups.values()) {
            boolean[] keep=new boolean[group.size()];
            for(int i=0;i<group.size();i++)for(int j=i+1;j<group.size();j++) {
                if(++comparisons>2000000)return new Result(false,List.of());
                var a=group.get(i);
                var b=group.get(j);
                if(a.disjoint(b)&&!a.exact.equals(b.exact)) {
                    keep[i]=keep[j]=true;
                }
            }
            List<Occurrence> selected=new ArrayList<>();
            for(int i=0;i<keep.length;i++)if(keep[i])selected.add(group.get(i));
            if(!selected.isEmpty())candidates.add(new Candidate(selected));
        }
        candidates.sort(Comparator.comparingInt((Candidate c)->c.occurrences.get(0).end-c.occurrences.get(0).start).reversed());
        Map<Candidate,Candidate> excluded=new LinkedHashMap<>();
        List<Candidate> maximal=new ArrayList<>();
        for(var c:candidates) {
            boolean subsumed=false;
            for(var larger:maximal) {
                if(larger.occurrences.get(0).end-larger.occurrences.get(0).start<=c.occurrences.get(0).end-c.occurrences.get(0).start)continue;
                boolean all=true;
                for(var o:c.occurrences) {
                    boolean found=false;
                    for(var p:larger.occurrences) {
                        if(++comparisons>2000000)return new Result(false,List.of());
                        if(o.inside(p)) {
                            found=true;
                            break;
                        }
                    }
                    if(!found) {
                        all=false;
                        break;
                    }
                }
                if(all) {
                    excluded.put(c,larger);
                    subsumed=true;
                    break;
                }
            }
            if(!subsumed)maximal.add(c);
        }
        return new Result(true,maximal,excluded);
    }
}
