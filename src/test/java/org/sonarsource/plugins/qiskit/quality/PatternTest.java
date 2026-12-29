package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
public final class PatternTest {
    static List<DuplicationMetrics.Op> block(String id,String q,String... p) {
        List<DuplicationMetrics.Op> out=new ArrayList<>();
        for(int i=0;i<p.length;i++)out.add(new DuplicationMetrics.Op(id+i,id+i,"rz","",List.of(q),List.of(),List.of(p[i]),true));
        return out;
    }
    static void check(boolean b) {
        if(!b)throw new AssertionError();
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        int n=0;
        for(int a=1;a<=10;a++)for(int b=11;b<=20;b++) {
            var x=block("a","q0","num:"+a,"num:"+a,"num:"+b);
            var y=block("b","q1","num:"+b,"num:"+b,"num:"+a);
            var z=block("c","q2","num:"+b,"num:"+a,"num:"+a);
            check(PatternNormalizer.key(x,true).equals(PatternNormalizer.key(y,true)));
            check(!PatternNormalizer.key(x,true).equals(PatternNormalizer.key(z,true)));
            check(DuplicationMetrics.measure(List.of(x,y),0,true).duplicated==2);
            check(DuplicationMetrics.measure(List.of(x,z),0,true).duplicated==0);
            n+=4;
        }
        check(PatternNormalizer.canonical("num:1.00").equals("num:1"));
        n++;
        check(!PatternNormalizer.key(block("a","q","symbol:x"),true).equals(PatternNormalizer.key(block("b","q","symbol:y"),true)));
        n++;
        System.out.println(n+" checks passed");
    }
}
