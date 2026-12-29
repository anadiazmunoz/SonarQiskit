package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
import static org.sonarsource.plugins.qiskit.quality.ModularityRules.*;
public class ModularityRulesTest {
    static int n;
    static void check(boolean b) {
        if(!b)throw new AssertionError("check "+n);
        n++;
    }
    static Observation a(Truth r,ObjectKind k,Truth t) {
        return incorporation("a","u","fixture:a",r,k,t);
    }
    static Observation c(Truth r,Truth i,Truth u) {
        return composition("c","u","fixture:c",r,i,u);
    }
    @org.junit.jupiter.api.Test
    void consolidatedChecks() {
        for(Truth t:Truth.values()) {
            check(a(Truth.YES,ObjectKind.VALID_ATOMIC_INSTRUCTION,t).state==State.COMPLIANT);
            check(a(Truth.YES,ObjectKind.UNKNOWN,t).state==State.UNRESOLVED);
            check(a(Truth.NO,ObjectKind.CIRCUIT,t).state==State.NOT_APPLICABLE);
            check(a(Truth.UNKNOWN,ObjectKind.CIRCUIT,t).state==State.UNRESOLVED);
            check(c(Truth.YES,Truth.YES,t).state==State.COMPLIANT);
            check(c(Truth.YES,t,Truth.YES).state==State.COMPLIANT);
            check(c(Truth.NO,t,t).state==State.NOT_APPLICABLE);
            check(c(Truth.UNKNOWN,t,t).state==State.UNRESOLVED);
        }
        check(a(Truth.YES,ObjectKind.CIRCUIT,Truth.YES).state==State.VIOLATION);
        check(a(Truth.YES,ObjectKind.CIRCUIT,Truth.NO).state==State.COMPLIANT);
        check(a(Truth.YES,ObjectKind.CIRCUIT,Truth.UNKNOWN).state==State.UNRESOLVED);
        check(a(Truth.YES,ObjectKind.OTHER,Truth.NO).state==State.UNRESOLVED);
        check(c(Truth.YES,Truth.NO,Truth.NO).state==State.VIOLATION);
        check(c(Truth.YES,Truth.NO,Truth.UNKNOWN).state==State.UNRESOLVED);
        check(c(Truth.YES,Truth.UNKNOWN,Truth.NO).state==State.UNRESOLVED);
        check(c(Truth.YES,Truth.UNKNOWN,Truth.UNKNOWN).state==State.UNRESOLVED);
        check(a(Truth.YES,ObjectKind.CIRCUIT,Truth.UNKNOWN).state==State.UNRESOLVED);
        System.out.println(n+" checks passed");
    }
}
