package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
public class DependencyTest {
    static Set<String> s(String... x) {
        return Set.of(x);
    }
    static DependencyMetrics.Op g(String... q) {
        return new DependencyMetrics.Op(DependencyMetrics.Kind.GATE,s(q),s(),s(),s());
    }
    static DependencyMetrics.Op op(DependencyMetrics.Kind k,Set<String> q,Set<String> r,Set<String>w,Set<String>c) {
        return new DependencyMetrics.Op(k,q,r,w,c);
    }
    static int count;
    static void check(List<DependencyMetrics.Op> a,int d,int n,int e,int p,int c) {
        var r=DependencyMetrics.measure(a);
        if(r.depth!=d||r.nodes!=n||r.edges!=e||r.components!=p||r.controls!=c||r.index!=e-n+2L*p+c)throw new AssertionError("unexpected result "+r.depth+","+r.nodes+","+r.edges+","+r.components);
        count++;
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        var G=DependencyMetrics.Kind.GATE;
        var N=DependencyMetrics.Kind.NONUNITARY;
        var B=DependencyMetrics.Kind.BARRIER;
        check(List.of(),0,0,0,0,0);
        check(List.of(g("a"),g("b")),1,2,0,2,0);
        check(List.of(g("a"),op(G,s("a","b"),s(),s(),s("a"))),2,2,1,1,1);
        check(List.of(g("a"),g("a"),op(B,s("a","b"),s(),s(),s()),g("b")),3,3,1,2,0);
        check(List.of(g("a"),op(N,s("a"),s(),s("c"),s()),op(G,s("b"),s("c"),s(),s()),op(G,s("d"),s("c"),s(),s())),2,4,3,1,0);
        check(List.of(g("a","b"),g("a","b")),2,2,1,1,0);
        check(List.of(g("a"),op(N,s("a"),s(),s(),s()),g("a")),2,3,2,1,0);
        for(int a=1;a<=30;a++)for(int b=1;b<=30;b++) {
            List<DependencyMetrics.Op> l=new ArrayList<>();
            for(int i=0;i<a;i++)l.add(g("a"));
            for(int i=0;i<b;i++)l.add(g("b"));
            check(l,Math.max(a,b),a+b,a+b-2,2,0);
        }
        System.out.println("PASS: "+count+" cases");
    }
}
