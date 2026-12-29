package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
/** Resolved evidence adapter. Does not execute Python or infer quantum state equivalence. */
public final class AnalysabilityRules {
    public enum Truth {
        YES, NO, UNKNOWN
    }
    private static State state(Truth t) {
        switch(Objects.requireNonNull(t)) {
            case YES:return State.VIOLATION;
            case NO:return State.COMPLIANT;
            default:return State.UNRESOLVED;
        }
    }
    public static Observation measurement(String event,String unit,Truth repeatsUnchanged,String evidence) {
        return new Observation(Rule.QCR01,event,unit,state(repeatsUnchanged),evidence);
    }
    public static Observation measureAll(String site,String unit,Truth existingRegister,Truth createsRegister,String evidence) {
        Objects.requireNonNull(existingRegister);
        Objects.requireNonNull(createsRegister);
        Truth t=existingRegister==Truth.NO||createsRegister==Truth.NO?Truth.NO:existingRegister==Truth.YES&&createsRegister==Truth.YES?Truth.YES:Truth.UNKNOWN;
        return new Observation(Rule.QCR02,site,unit,state(t),evidence);
    }
    public static Observation declaredQubit(String resource,String unit,Truth effectiveUse,String evidence) {
        Objects.requireNonNull(effectiveUse);
        return new Observation(Rule.QCR03,resource,unit,state(effectiveUse==Truth.YES?Truth.NO:effectiveUse==Truth.NO?Truth.YES:Truth.UNKNOWN),evidence);
    }
    /** Linear resolved trace only. Changes must be soundly classified upstream. */
    public static final class Trace {
        private final Map<String,Truth> prior=new HashMap<>();
        public Observation measure(String event,String unit,String qubit,String evidence) {
            Objects.requireNonNull(qubit);
            Observation o=measurement(event,unit,prior.getOrDefault(qubit,Truth.NO),evidence);
            prior.put(qubit,Truth.YES);
            return o;
        }
        public void stateChange(String qubit,Truth changes) {
            Objects.requireNonNull(qubit);
            Objects.requireNonNull(changes);
            Truth p=prior.getOrDefault(qubit,Truth.NO);
            if(changes==Truth.YES)prior.put(qubit,Truth.NO);
            else if(changes==Truth.UNKNOWN&&p!=Truth.NO)prior.put(qubit,Truth.UNKNOWN);
        }
    }
}
