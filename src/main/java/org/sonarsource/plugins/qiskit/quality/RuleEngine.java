package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
public final class RuleEngine {
    public enum State {
        OBSERVED, COMPLIANT, VIOLATION, NOT_APPLICABLE, UNRESOLVED
    }
    public enum Rule {
        QCR01(0),QCR02(0),QCR03(0),QCR04(1),QCR05(1),QCR06(2),QCR07(2),QCR08(2),QCR09(-1),QCR10(-1),QCR11(3),QCR12(4),QCR13(4);
        final int group;
        Rule(int g) {
            group=g;
        }
    }
    public static final class Observation {
        public final Rule rule;
        public final String id,unit,evidence;
        public final State state;
        public Observation(Rule r,String id,String unit,State s,String evidence) {
            rule=Objects.requireNonNull(r);
            this.id=required(id);
            this.unit=required(unit);
            state=Objects.requireNonNull(s);
            this.evidence=required(evidence);
        }
    }
    private static String required(String s) {
        if(s==null||s.trim().isEmpty())throw new IllegalArgumentException("missing identity/evidence");
        return s;
    }
}
