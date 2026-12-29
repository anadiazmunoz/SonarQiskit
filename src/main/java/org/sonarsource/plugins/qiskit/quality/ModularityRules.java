package org.sonarsource.plugins.qiskit.quality;
import java.util.Objects;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
public final class ModularityRules {
    private ModularityRules() {
    }
    public enum Truth {
        YES, NO, UNKNOWN
    }
    public enum ObjectKind {
        CIRCUIT, VALID_ATOMIC_INSTRUCTION, OTHER, UNKNOWN
    }
    // Receiver/method resolution is supplied by the semantic adapter.
    public static Observation incorporation(String id,String unit,String evidence,Truth resolved,ObjectKind object,Truth structuralIntegration) {
        Objects.requireNonNull(resolved);
        Objects.requireNonNull(object);
        Objects.requireNonNull(structuralIntegration);
        State s;
        if(resolved==Truth.NO) s=State.NOT_APPLICABLE;
        else if(resolved==Truth.UNKNOWN || object==ObjectKind.UNKNOWN || object==ObjectKind.OTHER) s=State.UNRESOLVED;
        else if(object==ObjectKind.VALID_ATOMIC_INSTRUCTION) s=State.COMPLIANT;
        else s=structuralIntegration==Truth.YES?State.VIOLATION:structuralIntegration==Truth.NO?State.COMPLIANT:State.UNRESOLVED;
        return new Observation(Rule.QCR04,id,unit,s,evidence);
    }
    public static Observation composition(String id,String unit,String evidence,Truth resolved,Truth inplace,Truth consumed) {
        Objects.requireNonNull(resolved);
        Objects.requireNonNull(inplace);
        Objects.requireNonNull(consumed);
        State s;
        if(resolved==Truth.NO) s=State.NOT_APPLICABLE;
        else if(resolved==Truth.UNKNOWN) s=State.UNRESOLVED;
        else if(inplace==Truth.YES || consumed==Truth.YES) s=State.COMPLIANT;
        else if(inplace==Truth.NO && consumed==Truth.NO) s=State.VIOLATION;
        else s=State.UNRESOLVED;
        return new Observation(Rule.QCR05,id,unit,s,evidence);
    }
}
