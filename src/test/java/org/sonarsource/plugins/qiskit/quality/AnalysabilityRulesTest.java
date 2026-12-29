package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.AnalysabilityRules.*;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
public class AnalysabilityRulesTest {
    static int n;
    static void check(boolean b) {
        if(!b)throw new AssertionError("check "+n);
        n++;
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        for(Truth a:Truth.values())for(Truth b:Truth.values()) {
            State expected=a==Truth.NO||b==Truth.NO?State.COMPLIANT:a==Truth.YES&&b==Truth.YES?State.VIOLATION:State.UNRESOLVED;
            check(measureAll("s","u",a,b,"e").state==expected);
        }
        for(Truth a:Truth.values()) {
            check(declaredQubit("q","u",a,"e").state==(a==Truth.YES?State.COMPLIANT:a==Truth.NO?State.VIOLATION:State.UNRESOLVED));
            Trace t=new Trace();
            check(t.measure("m1","u","q","e").state==State.COMPLIANT);
            t.stateChange("q",a);
            check(t.measure("m2","u","q","e").state==(a==Truth.YES?State.COMPLIANT:a==Truth.NO?State.VIOLATION:State.UNRESOLVED));
            check(t.measure("m3","u","other","e").state==State.COMPLIANT);
            check(t.measure("m4","u","q","e").state==State.VIOLATION);
        }
        List<Observation> obs=new ArrayList<>();
        for(int i=0;i<5;i++)obs.add(declaredQubit("q"+i,"module",i<3?Truth.YES:Truth.NO,"declaration"));
        for(int i=0;i<3;i++)obs.add(measurement("m"+i,"module",Truth.NO,"measurement"));
        check(obs.size()==8 && obs.stream().filter(x->x.state==State.VIOLATION).count()==2);
        System.out.println(n+" checks passed");
    }
}
