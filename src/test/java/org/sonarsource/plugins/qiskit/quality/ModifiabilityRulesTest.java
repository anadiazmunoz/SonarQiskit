package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.ModifiabilityRules.*;
import static org.sonarsource.plugins.qiskit.quality.ModifiabilityRules.Truth.*;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
public class ModifiabilityRulesTest {
    static int n;
    static void check(State expected,Observation actual) {
        if(expected!=actual.state)throw new AssertionError(expected+" != "+actual.state);
        n++;
    }
    static ApiEvidence api(Visibility v,Lifecycle l,Truth r) {
        return new ApiEvidence("synthetic.symbol","2.5.2","synthetic test evidence",v,l,r);
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        for(Truth q:Truth.values())for(Visibility v:Visibility.values())for(Visibility w:Visibility.values()) {
            State expected=q==NO?State.NOT_APPLICABLE:q==UNKNOWN?State.UNRESOLVED:v==Visibility.NON_PUBLIC||w==Visibility.NON_PUBLIC?State.VIOLATION:v==Visibility.UNKNOWN||w==Visibility.UNKNOWN?State.UNRESOLVED:State.COMPLIANT;
            check(expected,imports("i","u","test",q,"2.5.2",List.of(api(v,Lifecycle.ACTIVE,NO),api(w,Lifecycle.ACTIVE,NO))));
        }
        for(Truth q:Truth.values())for(Truth p:Truth.values())for(Truth a:Truth.values())for(Truth g:Truth.values()) {
            State expected=q==NO?State.NOT_APPLICABLE:q!=YES||p!=YES?State.UNRESOLVED:a==NO||g==NO?State.COMPLIANT:a==YES&&g==YES?State.VIOLATION:State.UNRESOLVED;
            check(expected,mutation("m","u","test",q,p,a,g));
        }
        for(Truth q:Truth.values())for(Lifecycle l:Lifecycle.values())for(Truth r:Truth.values()) {
            State expected=q==NO?State.NOT_APPLICABLE:q==UNKNOWN?State.UNRESOLVED:l==Lifecycle.REMOVED?State.VIOLATION:l==Lifecycle.ACTIVE?State.COMPLIANT:l==Lifecycle.DEPRECATED&&r==YES?State.VIOLATION:l==Lifecycle.DEPRECATED&&r==NO?State.COMPLIANT:State.UNRESOLVED;
            check(expected,reference("r","u","test",q,"2.5.2",api(Visibility.PUBLIC,l,r)));
        }
        check(State.UNRESOLVED,imports("i","u","test",YES,"2.5.2",List.of()));
        check(State.UNRESOLVED,reference("r","u","test",YES,"2.5.2",null));
        check(State.UNRESOLVED,reference("r","u","test",YES,"2.5.3",api(Visibility.PUBLIC,Lifecycle.REMOVED,YES)));
        check(State.UNRESOLVED,imports("i","u","test",YES,"2.5.2",List.of(new ApiEvidence("x","2.5.2","",Visibility.NON_PUBLIC,Lifecycle.UNKNOWN,UNKNOWN))));
        List<Observation> obs=List.of(imports("i","u","test",YES,"2.5.2",List.of(api(Visibility.NON_PUBLIC,Lifecycle.ACTIVE,NO),api(Visibility.NON_PUBLIC,Lifecycle.ACTIVE,NO))),mutation("m","u","test",YES,YES,NO,YES),reference("r","u","test",YES,"2.5.2",api(Visibility.PUBLIC,Lifecycle.REMOVED,YES)));
        if (obs.size()!=3 || obs.stream().filter(x->x.state==State.VIOLATION).count()!=2) throw new AssertionError();
        System.out.println("ModifiabilityRules: "+n+" checks passed");
    }
}
