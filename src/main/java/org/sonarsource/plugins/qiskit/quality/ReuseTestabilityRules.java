package org.sonarsource.plugins.qiskit.quality;
import java.util.Objects;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.*;
public final class ReuseTestabilityRules {
    private ReuseTestabilityRules() {
    }
    public enum Truth {
        YES, NO, UNKNOWN
    }
    private static State evaluate(Truth applicable, Truth compliant) {
        Objects.requireNonNull(applicable);
        Objects.requireNonNull(compliant);
        return applicable==Truth.NO?State.NOT_APPLICABLE:applicable==Truth.UNKNOWN||compliant==Truth.UNKNOWN?State.UNRESOLVED:compliant==Truth.YES?State.COMPLIANT:State.VIOLATION;
    }
    private static Truth and(Truth... values) {
        boolean unknown=false;
        for(Truth v:values) {
            Objects.requireNonNull(v);
            if(v==Truth.NO)return Truth.NO;
            if(v==Truth.UNKNOWN)unknown=true;
        }
        return unknown?Truth.UNKNOWN:Truth.YES;
    }
    private static Truth not(Truth v) {
        return v==Truth.YES?Truth.NO:v==Truth.NO?Truth.YES:Truth.UNKNOWN;
    }
    // sites counts distinct incorporation sites, not runtime executions; null means unresolved.
    public static Observation encapsulation(String id,String unit,String evidence,Truth completeComponent,Integer sites,Truth requiresCompose,Truth modifiedBetweenUses,Truth encapsulated) {
        if(sites!=null&&sites<0)throw new IllegalArgumentException("negative site count");
        Truth applicable=and(completeComponent,sites==null?Truth.UNKNOWN:sites>=2?Truth.YES:Truth.NO,not(requiresCompose),not(modifiedBetweenUses));
        return new Observation(Rule.QCR11,id,unit,evaluate(applicable,encapsulated),evidence);
    }
    public enum Seed {
        TRANSPILER, SIMULATOR
    }
    public static Observation seed(String callSite,String unit,String evidence,Seed seed,Truth reproducibilityScope,Truth required,Truth controlsMechanism) {
        Objects.requireNonNull(seed);
        if(callSite==null||callSite.isBlank())throw new IllegalArgumentException("missing call site");
        return new Observation(Rule.QCR12,callSite.length()+":"+callSite+":"+seed.name(),unit,evaluate(and(reproducibilityScope,required),controlsMechanism),evidence);
    }
    public static Observation stochasticExtension(String id,String unit,String evidence,Truth customExtension,Truth stochastic,Truth configurableSeed,Truth controlsRandomness) {
        return new Observation(Rule.QCR13,id,unit,evaluate(and(customExtension,stochastic),and(configurableSeed,controlsRandomness)),evidence);
    }
}
