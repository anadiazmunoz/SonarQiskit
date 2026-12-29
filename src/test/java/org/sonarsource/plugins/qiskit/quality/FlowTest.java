package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
public class FlowTest {
    static FlowMetrics.Step gate(String q) {
        return new FlowMetrics.Instruction(new DependencyMetrics.Op(DependencyMetrics.Kind.GATE,Set.of(q),Set.of(),Set.of(),Set.of()));
    }
    static FlowMetrics.Step branch(List<FlowMetrics.Step> a,List<FlowMetrics.Step> b) {
        return new FlowMetrics.Decision(Set.of(),List.of(a,b));
    }
    static boolean edge(FlowMetrics.Result r,int a,int b) {
        return r.edges.contains(((long)a<<32)|b);
    }
    static void check(boolean b) {
        if(!b)throw new AssertionError();
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        int count=0;
        for(int a=0;a<30;a++)for(int b=0;b<30;b++) {
            List<FlowMetrics.Step> x=new ArrayList<>(),y=new ArrayList<>();
            for(int i=0;i<a;i++)x.add(gate("q"));
            for(int i=0;i<b;i++)y.add(gate("q"));
            FlowMetrics.Result r=FlowMetrics.measure(List.of(gate("q"),branch(x,y),gate("q")));
            check(r.metrics.depth==2+Math.max(a,b));
            check(r.metrics.nodes==3+a+b);
            if(a>0&&b>0)check(!edge(r,1+a,2+a));
            count++;
        }
        FlowMetrics.Result r=FlowMetrics.measure(List.of(branch(List.of(gate("a")),List.of(gate("a"))),gate("a")));
        check(r.metrics.depth==2&&edge(r,0,1)&&edge(r,0,2)&&edge(r,1,3)&&edge(r,2,3)&&!edge(r,1,2));
        count++;
        r=FlowMetrics.measure(List.of(gate("a"),branch(List.of(gate("a")),List.of()),gate("a")));
        check(edge(r,0,3)&&edge(r,2,3)&&r.metrics.depth==3);
        count++;
        r=FlowMetrics.measure(List.of(branch(List.of(branch(List.of(gate("a")),List.of(gate("a")))),List.of(gate("a"))),gate("a")));
        check(r.metrics.depth==2&&r.metrics.nodes==6);
        count++;
        System.out.println(count+" scenarios passed");
    }
}
