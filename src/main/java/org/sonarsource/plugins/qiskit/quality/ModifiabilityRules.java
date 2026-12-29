package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
public final class ModifiabilityRules {
    private ModifiabilityRules() {
    }
    public enum Truth {
        YES, NO, UNKNOWN
    }
    public enum Visibility {
        PUBLIC, NON_PUBLIC, UNKNOWN
    }
    public enum Lifecycle {
        ACTIVE, DEPRECATED, REMOVED, UNKNOWN
    }
    public static final class ApiEvidence {
        public final String symbol, version, documentation;
        public final Visibility visibility;
        public final Lifecycle lifecycle;
        public final Truth replacement;
        public ApiEvidence(String symbol,String version,String documentation,Visibility visibility,Lifecycle lifecycle,Truth replacement) {
            this.symbol=Objects.requireNonNull(symbol);
            this.version=Objects.requireNonNull(version);
            this.documentation=Objects.requireNonNull(documentation);
            this.visibility=Objects.requireNonNull(visibility);
            this.lifecycle=Objects.requireNonNull(lifecycle);
            this.replacement=Objects.requireNonNull(replacement);
        }
        boolean verified(String reference) {
            return !symbol.isBlank()&&!reference.isBlank()&&reference.equals(version)&&!documentation.isBlank();
        }
    }
    public static Observation imports(String id,String unit,String evidence,Truth qiskit,String reference,List<ApiEvidence> symbols) {
        Objects.requireNonNull(qiskit);
        Objects.requireNonNull(symbols);
        Objects.requireNonNull(reference);
        State state=State.UNRESOLVED;
        if(qiskit==Truth.NO)state=State.NOT_APPLICABLE;
        else if(qiskit==Truth.YES&&!symbols.isEmpty()) {
            boolean unknown=false,violation=false;
            for(ApiEvidence a:symbols) {
                if(!a.verified(reference)||a.visibility==Visibility.UNKNOWN)unknown=true;
                else if(a.visibility==Visibility.NON_PUBLIC)violation=true;
            }
            state=violation?State.VIOLATION:unknown?State.UNRESOLVED:State.COMPLIANT;
        }
        return new Observation(Rule.QCR06,id,unit,state,evidence);
    }
    // provenanceResolved means the circuit's transpilation history is known, including known absence.
    public static Observation mutation(String id,String unit,String evidence,Truth circuitMutation,Truth provenanceResolved,Truth afterLevelThree,Truth gateAdded) {
        Objects.requireNonNull(circuitMutation);
        Objects.requireNonNull(provenanceResolved);
        Objects.requireNonNull(afterLevelThree);
        Objects.requireNonNull(gateAdded);
        State state;
        if(circuitMutation==Truth.NO)state=State.NOT_APPLICABLE;
        else if(circuitMutation!=Truth.YES||provenanceResolved!=Truth.YES)state=State.UNRESOLVED;
        else if(afterLevelThree==Truth.NO||gateAdded==Truth.NO)state=State.COMPLIANT;
        else if(afterLevelThree==Truth.YES&&gateAdded==Truth.YES)state=State.VIOLATION;
        else state=State.UNRESOLVED;
        return new Observation(Rule.QCR07,id,unit,state,evidence);
    }
    public static Observation reference(String id,String unit,String evidence,Truth qiskit,String version,ApiEvidence api) {
        Objects.requireNonNull(qiskit);
        Objects.requireNonNull(version);
        State state=State.UNRESOLVED;
        if(qiskit==Truth.NO)state=State.NOT_APPLICABLE;
        else if(qiskit==Truth.YES&&api!=null&&api.verified(version)) {
            switch(api.lifecycle) {
                case ACTIVE:state=State.COMPLIANT;
                break;
                case REMOVED:state=State.VIOLATION;
                break;
                case DEPRECATED:state=api.replacement==Truth.YES?State.VIOLATION:api.replacement==Truth.NO?State.COMPLIANT:State.UNRESOLVED;
                break;
                default:break;
            }
        }
        return new Observation(Rule.QCR08,id,unit,state,evidence);
    }
}
