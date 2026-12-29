package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
import static org.sonarsource.plugins.qiskit.quality.ReuseTestabilityRules.*;
import static org.sonarsource.plugins.qiskit.quality.ReuseTestabilityRules.Truth.*;
public class ReuseTestabilityRulesTest {
    static int n=0;
    static void check(boolean b) {
        if(!b)throw new AssertionError("case "+n);
        n++;
    }
    static State expected(boolean excluded,boolean unknown,Truth compliance) {
        return excluded?State.NOT_APPLICABLE:unknown||compliance==UNKNOWN?State.UNRESOLVED:compliance==YES?State.COMPLIANT:State.VIOLATION;
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        for(Truth c:Truth.values())for(Integer s:new Integer[] {
            null,0,1,2,3
        }
        )for(Truth r:Truth.values())for(Truth m:Truth.values())for(Truth e:Truth.values()) {
            boolean excluded=c==NO||(s!=null&&s<2)||r==YES||m==YES;
            boolean unknown=c==UNKNOWN||s==null||r==UNKNOWN||m==UNKNOWN;
            check(encapsulation("a","u","source",c,s,r,m,e).state==expected(excluded,unknown,e));
        }
        for(Seed k:Seed.values())for(Truth scope:Truth.values())for(Truth req:Truth.values())for(Truth flow:Truth.values())check(seed("a","u","source",k,scope,req,flow).state==expected(scope==NO||req==NO,scope==UNKNOWN||req==UNKNOWN,flow));
        for(Truth c:Truth.values())for(Truth s:Truth.values())for(Truth f:Truth.values())for(Truth r:Truth.values()) {
            Truth compliance=f==NO||r==NO?NO:f==UNKNOWN||r==UNKNOWN?UNKNOWN:YES;
            check(stochasticExtension("a","u","source",c,s,f,r).state==expected(c==NO||s==NO,c==UNKNOWN||s==UNKNOWN,compliance));
        }
        List<Observation> obs=Arrays.asList(encapsulation("a","u","source",YES,2,NO,NO,NO),seed("b","u","source",Seed.TRANSPILER,YES,YES,YES),seed("b","u","source",Seed.SIMULATOR,YES,YES,NO),stochasticExtension("c","u","source",YES,YES,YES,YES));
        check(obs.stream().filter(x->x.rule.group==3 && x.state==State.VIOLATION).count()==1);
        check(obs.stream().filter(x->x.rule.group==4 && x.state==State.VIOLATION).count()==1);
        System.out.println(n+" checks passed");
    }
}
