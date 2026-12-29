package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
public class MaximalTest {
    static DuplicationMetrics.Op op(String id,String type,int p) {
        return new DuplicationMetrics.Op(id,id,type,"",List.of("q"),List.of(),List.of("num:"+p),true);
    }
    static void check(boolean b) {
        if(!b)throw new AssertionError();
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        int n=0;
        for(int a=0;a<10;a++)for(int b=0;b<10;b++) {
            var r=MaximalPatternDetector.detect(List.of(List.of(op("a","rx",a)),List.of(op("b","rx",b))),true);
            check(r.complete&&r.candidates.size()==(a==b?0:1));
            n++;
        }
        var r=MaximalPatternDetector.detect(List.of(List.of(op("a","rx",1),op("b","ry",2)),List.of(op("c","rx",3),op("d","ry",4))),true);
        check(r.candidates.size()==1&&r.candidates.get(0).occurrences.get(0).end==2);
        n++;
        r=MaximalPatternDetector.detect(List.of(List.of(op("a","rx",1),op("b","ry",2)),List.of(op("c","rx",3),op("d","ry",4)),List.of(op("e","rx",5))),true);
        check(r.candidates.size()==2);
        n++;
        check(!MaximalPatternDetector.detect(List.of(),false).complete);
        n++;
        System.out.println(n+" checks passed");
    }
}
