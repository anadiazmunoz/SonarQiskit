package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
/** Adapter for resolved circuit identities. Never parses or executes Python. */
public final class StructuralMetrics {
    private StructuralMetrics() {
    }
    public enum Kind {
        UNITARY, NONUNITARY, BARRIER, UNKNOWN
    }
    public static final class Operation {
        public final Kind kind;
        public final List<String> operands;
        public Operation(Kind kind,List<String> operands) {
            this.kind=Objects.requireNonNull(kind);
            this.operands=List.copyOf(operands);
            if(new HashSet<>(operands).size()!=operands.size())throw new IllegalArgumentException("duplicate operand");
            if(kind==Kind.UNITARY&&operands.isEmpty())throw new IllegalArgumentException("missing gate operands");
        }
    }
    public static final class Circuit {
        public final Set<String> declared,ancillas;
        public final List<Operation> operations;
        public final boolean declarationsComplete,ancillasComplete,operationsComplete;
        public Circuit(Set<String> declared,Set<String> ancillas,List<Operation> operations,boolean declarationsComplete,boolean ancillasComplete,boolean operationsComplete) {
            this.declared=Set.copyOf(declared);
            this.ancillas=Set.copyOf(ancillas);
            this.operations=List.copyOf(operations);
            this.declarationsComplete=declarationsComplete;
            this.ancillasComplete=ancillasComplete;
            this.operationsComplete=operationsComplete;
            if(!declared.containsAll(ancillas))throw new IllegalArgumentException("undeclared ancilla");
            if(declarationsComplete)for(Operation o:operations)if(!declared.containsAll(o.operands))throw new IllegalArgumentException("undeclared operand");
        }
    }
    public static final class Counts {
        public final Long width,ancillas,gates,complexGates;
        private Counts(Long w,Long a,Long g,Long c) {
            width=w;
            ancillas=a;
            gates=g;
            complexGates=c;
        }
    }
    public static Counts measure(Circuit c) {
        long g=0,h=0;
        boolean complete=c.operationsComplete;
        for(Operation o:c.operations) {
            if(o.kind==Kind.UNKNOWN)complete=false;
            if(o.kind==Kind.UNITARY) {
                g++;
                if(o.operands.size()>=3)h++;
            }
        }
        return new Counts(c.declarationsComplete?(long)c.declared.size():null,c.declarationsComplete&&c.ancillasComplete?(long)c.ancillas.size():null,complete?g:null,complete?h:null);
    }
}
