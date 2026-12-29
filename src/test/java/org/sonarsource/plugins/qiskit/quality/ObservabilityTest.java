package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
public class ObservabilityTest {
    static int n;
    static Observability.Op m(String id,String q,String c) {
        return new Observability.Op(id,Observability.Kind.MEASURE,Set.of(q),Set.of(),Set.of(c),true);
    }
    static Observability.Op g(String id,String q,String... reads) {
        return new Observability.Op(id,Observability.Kind.OPERATION,Set.of(q),Set.of(reads),Set.of(),true);
    }
    static void check(List<Observability.Step> s,int u,int r,int i,int p) {
        var x=Observability.measure(s);
        if(x.used.size()!=u||x.retained.size()!=r||x.intermediate.size()!=i||x.postMeasurement.size()!=p)throw new AssertionError(x.used+" "+x.retained+" "+x.intermediate+" "+x.postMeasurement);
        n++;
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        check(List.of(),0,0,0,0);
        check(List.of(g("h","q0"),m("m","q0","c0")),1,1,0,0);
        check(List.of(m("a","q0","c"),m("b","q1","c")),2,1,0,0);
        check(List.of(m("a","q0","c"),g("x","q1","c")),2,1,1,1);
        check(List.of(m("a","q0","c"),g("x","q0")),1,0,1,1);
        check(List.of(m("a","q0","c"),new Observability.Choice(List.of(List.of(m("b","q1","c")),List.of()))),2,0,0,0);
        check(List.of(new Observability.Choice(List.of(List.of(m("a","q0","c")),List.of(g("x","q1"))))),2,0,0,0);
        check(List.of(m("a","q0","c"),m("b","q1","c"),g("x","q2","c")),3,1,1,1);
        check(List.of(new Observability.Op("a",Observability.Kind.MEASURE,Set.of("q"),Set.of(),Set.of("c"),false)),1,0,0,0);
        for(int k=1;k<=32;k++)for(int j=0;j<=k;j++) {
            List<Observability.Step> s=new ArrayList<>();
            for(int q=0;q<k;q++)s.add(g("g"+q,"q"+q));
            for(int q=0;q<j;q++)s.add(m("m"+q,"q"+q,"c"+q));
            check(s,k,j,0,0);
        }
        System.out.println("PASS "+n+" scenarios");
    }
}
