package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
/** Measurement over resolved construction-local identities. Adapter supplies evidence. */
public final class ModularityMetrics {
    private ModularityMetrics() {
    }
    public static final class Instance {
        public final String unit,id;
        public final long operations,depth;
        public final Set<String> externalSites;
        public Instance(String unit,String id,long operations,long depth,Collection<String> externalSites) {
            this.unit=Objects.requireNonNull(unit);
            this.id=Objects.requireNonNull(id);
            this.operations=operations;
            this.depth=depth;
            this.externalSites=Set.copyOf(externalSites);
            if(this.externalSites.size()>operations)throw new IllegalArgumentException("external count");
        }
    }
    public static final class Interaction {
        public final String a,b;
        public Interaction(String a,String b) {
            this.a=Objects.requireNonNull(a);
            this.b=Objects.requireNonNull(b);
        }
    }
    public static final class Resource {
        public final String id;
        public final Set<String> units;
        public final boolean implicit;
        public Resource(String id,Collection<String> units,boolean implicit) {
            this.id=Objects.requireNonNull(id);
            this.units=Set.copyOf(units);
            this.implicit=implicit;
            if(implicit&&this.units.size()<2)throw new IllegalArgumentException("implicit crossing");
        }
    }
}
