package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.Program;
import org.sonarsource.plugins.qiskit.semantic.SemanticAnalyzer;
import static org.sonarsource.plugins.qiskit.semantic.Program.*;

/** One explicit assessment selection. Never reads files, executes Python or consults Sonar profiles. */
public final class QualityAnalyzer {
    public enum Fact {
        STRUCTURAL_INTEGRATION("QCR04"), COMPOSE_REQUIRED("QCR11"), MODIFIED_BETWEEN_USES("QCR11"),
        OBSERVABLE_RANDOMNESS("QCR13"), CONFIGURABLE_SEED("QCR13"), SEED_CONTROLS_SOURCE("QCR13");
        final String prefix;
        Fact(String rule) { prefix=rule+":"; }
    }

    /** Reviewed facts refer to observation IDs from a first pass over this exact source selection. */
    public static final class Review {
        private final String digest, reference;
        private final Map<String,Map<Fact,Boolean>> facts;
        public Review(String digest,String reference,Map<String,Map<Fact,Boolean>> facts) {
            if (reference.isBlank()) throw new IllegalArgumentException("Review reference");
            this.digest=Objects.requireNonNull(digest);
            this.reference=reference;
            Map<String,Map<Fact,Boolean>> copy=new TreeMap<>();
            facts.forEach((id,values)->{
                if (values.keySet().stream().anyMatch(f->!id.startsWith(f.prefix)))
                    throw new IllegalArgumentException("Fact for wrong rule");
                copy.put(id,Map.copyOf(values));
            });
            this.facts=Map.copyOf(copy);
        }
        Boolean lookup(Fact fact,String site) {
            return facts.getOrDefault(fact.prefix+site,Map.of()).get(fact);
        }
    }

    public static final class Context {
        public final boolean reproducibility, historicalRemovals;
        public final Set<ReuseTestabilityRules.Seed> requiredSeeds;
        public final Map<String,ModifiabilityRules.ApiEvidence> catalog;
        public final String revision;

        public Context(String revision,boolean reproducibility,Set<ReuseTestabilityRules.Seed> required,
                       boolean historicalRemovals, Map<String,ModifiabilityRules.ApiEvidence> catalog) {
            if (revision.isBlank()) throw new IllegalArgumentException("Evidence revision");
            this.revision=revision;
            this.reproducibility=reproducibility;
            this.requiredSeeds=Set.copyOf(required);
            this.historicalRemovals=historicalRemovals;
            this.catalog=Map.copyOf(catalog);
            this.catalog.forEach((key,value)->{
                if (!key.equals(value.symbol) || !value.verified(ModelConfig.API))
                    throw new IllegalArgumentException("Invalid API evidence for "+key);
            });
        }

        public static Context ordinary() { return new Context("sdk-"+ModelConfig.API,false,Set.of(),false,ApiCatalog.sdk()); }
    }

    public String analyze(SourceDocument doc) {
        return evaluate(new SemanticAnalyzer().analyze(doc),Context.ordinary());
    }

    public String evaluate(Program program,Context context) {
        return evaluate(program,context,null);
    }

    public String evaluate(Program program,Context context,Review review) {
        AssessmentBuilder b=new AssessmentBuilder(program);
        if (review!=null && !review.digest.equals(b.digest()))
            throw new IllegalArgumentException("Review belongs to different sources");
        String revision=context.revision+":"+context.reproducibility+":"+new TreeSet<>(context.requiredSeeds)
            +":"+context.historicalRemovals+(review==null?"":":review="+review.reference);
        b.row("metadata","catalog","selection","CONTEXT","","","",context.catalog.isEmpty()?
            (context.historicalRemovals?"historical-only":"partial-removal-only"):context.revision);
        if (review!=null) new TreeMap<>(review.facts).forEach((id,facts)->
            new TreeMap<>(facts).forEach((fact,value)->
                b.row("metadata","review",id,"CONTEXT","","","",review.reference+" "+fact+"="+value)));
        for (var module:program.modules.values()) {
            b.row("metadata","source",module.name,"CONTEXT","","","",module.source.id);
        }
        for (var invocation:program.calls) if (invocation.action==Action.EXECUTE || invocation.action==Action.CONFIGURE)
            b.row("metadata","simulator_version","selection","UNRESOLVED","","",
                AssessmentBuilder.site(invocation.site),"External runtime not inspected");
        for (var node:program.originalCalls)
            b.row("source","call",b.owners.getOrDefault(node,node.span.sourceId),"OBSERVED","","",AssessmentBuilder.site(node),String.valueOf(node.value));
        for (var entry:new TreeMap<>(context.catalog).entrySet()) {
            var a=entry.getValue();
            b.row("metadata","api_evidence",entry.getKey(),"CONTEXT","","","",
                a.version+" "+a.visibility+" "+a.lifecycle+" "+a.replacement+" "+a.documentation);
        }
        if (program.modules.isEmpty() || program.modules.values().stream().anyMatch(m->m.syntax.root.isEmpty())) {
            b.blockAll();
            b.row("context","quantum_source_statements","selection","UNRESOLVED","","","","Missing syntax tree");
            return b.finish(revision);
        }
        // Direct unresolved bit operands are handled in occurrence order by CircuitTrace.add.
        // Match AST span identity, never just a line number or variable spelling.
        Set<String> localOperands=new HashSet<>();
        for (Invocation op:program.operations) {
            if (!EnumSet.of(Action.GATE,Action.MEASURE,Action.RESET,Action.INITIALIZE,
                    Action.BARRIER,Action.APPEND).contains(op.action) ||
                    op.receiver.filter(v->v.type==Type.CIRCUIT).isEmpty()) continue;
            for (Value operand:op.operands())
                if (operand.type==Type.UNKNOWN) localOperands.add(AssessmentBuilder.site(operand.origin));
        }
        boolean inventory=true, complete=true, globalUncertainty=false;
        for (var d:program.diagnostics) {
            if (d.reason.startsWith("Recursive") || d.reason.contains("budget") ||
                d.reason.contains("limit") || d.reason.equals("Uncertain control flow") ||
                d.reason.startsWith("Cyclic import") || d.state==State.ERROR || d.state==State.UNSUPPORTED)
                inventory=false;
            if (!localOperands.contains(AssessmentBuilder.span(d.span)) ||
                    !(d.state==State.UNKNOWN || d.state==State.PARTIAL && d.reason.equals("Unresolved operand")))
                globalUncertainty=true;
            complete=false;
        }
        if (!inventory || !complete && program.circuits.isEmpty()) b.blockAll();
        if (!complete) b.blocked.addAll(List.of("IRQ_ANALIZ","IRQ_MODUL","IRQ_MODIF","IRQ_REUT","IRQ_PROB"));
        Map<Value,CircuitTrace> traces=new LinkedHashMap<>();
        long resources=0;
        for (Value circuit:program.circuits) {
            CircuitTrace trace=new CircuitTrace(circuit,inventory);
            resources+=trace.declared.size()+trace.classical.size();
            if (resources>50000) {
                b.blockAll();
                b.diagnostic("LIMIT","Project resource budget",circuit.origin);
                return b.finish(revision);
            }
            trace.complete &= !globalUncertainty;
            traces.put(circuit,trace);
        }
        var history=new ConstructionHistory(traces,b);
        for (Invocation op:program.operations) {
            Value receiver=op.receiver.orElse(null);
            if (receiver!=null && receiver.type==Type.INSTRUCTION && !receiver.members.isEmpty())
                receiver=receiver.members.get(0);
            CircuitTrace trace=traces.get(receiver);
            if (trace!=null) history.accept(trace,op);
        }
        Set<String> statements=new TreeSet<>();
        for (Invocation call:program.calls) {
            switch (call.action) {
                case CONSTRUCT: case GATE: case MEASURE: case BARRIER: case RESET:
                case INITIALIZE: case COMPOSE: case APPEND:
                    var node=call.site;
                    while (b.parents.containsKey(node) && node.kind!=org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind.STATEMENT
                           && node.kind!=org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind.ASSIGN
                           && b.parents.get(node).kind!=org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind.MODULE
                           && b.parents.get(node).kind!=org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind.BLOCK)
                        node=b.parents.get(node);
                    statements.add(AssessmentBuilder.site(node));
                    break;
                default: break;
            }
        }
        b.row("context","quantum_source_statements","selection",complete?"RESOLVED":"UNRESOLVED",
            statements.size(),"",String.join(";",statements),"Distinct construction and operation statements");
        TraceMetrics metrics=new TraceMetrics(b);
        TracePatterns patterns=new TracePatterns(b);
        IrRules rules=new IrRules(b,context,review);
        for (CircuitTrace t:traces.values()) {
            var c=t.structural();
            var counts=StructuralMetrics.measure(c);
            if (counts.width==null) b.blocked.addAll(List.of("CW","AQ"));
            if (counts.gates==null) b.blocked.add("CCG");
            String id=t.circuit.name;
            var origin=t.circuit.origin;
            if (counts.width!=null) {
                for (var r:t.circuit.members)
                    b.row("declaration",r.type.name(),id,"OBSERVED",r.number.getAsInt(),"",AssessmentBuilder.site(r.origin),r.name);
                b.raw("CW","CW",id,origin,counts.width);
                if (!t.designationKnown) b.blocked.add("AQ");
                b.row("metadata","ancilla_criterion",id,"CONTEXT","","",AssessmentBuilder.site(origin),
                    "AncillaRegister or exact register label ancilla/ancillary (case insensitive)");
                for (String resource:t.ancillas)
                    b.row("AQ","designation",id,"OBSERVED","","",AssessmentBuilder.site(origin),
                        resource+(t.namedAncillas.contains(resource)?" named":" typed"));
                b.raw("AQ","N_Anc_typed",id,origin,counts.ancillas-t.namedAncillas.size());
                b.raw("AQ","N_Anc_named",id,origin,t.namedAncillas.size());
                b.raw("AQ","NAnc",id,origin,counts.ancillas);
                b.raw("AQ","declared",id,origin,counts.width);
                b.raw("AQ","ancilla_share",id,origin,counts.ancillas,counts.width);
            }
            if (counts.gates!=null) {
                for (int arity=1;arity<=2;arity++) {
                    int size=arity;
                    long total=c.operations.stream().filter(op->op.kind==StructuralMetrics.Kind.UNITARY &&
                        op.operands.size()==size).count();
                    b.raw("CCG","NP_CP"+(4-size),id,origin,total);
                    b.raw("CCG","DP_CP"+(4-size),id,origin,total,counts.gates);
                }
                b.raw("CCG","NPUE",id,origin,counts.gates);
                b.raw("CCG","NP_CP1",id,origin,counts.complexGates);
                b.raw("CCG","CCG",id,origin,counts.complexGates,counts.gates);
            }
            for (var event:t.events)
                b.row("event",event.call.name,event.unit,t.complete?"OBSERVED":"UNRESOLVED","","",
                    AssessmentBuilder.site(event.call.site),event.id+" "+event.instance+" q="+event.q+
                    " guard="+(event.control==null?"none":AssessmentBuilder.site(event.control.site))+
                    " alternative="+event.call.alternative()+" reads="+new TreeSet<>(event.reads)+" writes="+event.writes+" controls="+new TreeSet<>(event.controls));
            rules.trace(t);
            try {
                metrics.accept(t);
                patterns.accept(t);
            } catch (IllegalArgumentException | ArithmeticException ex) {
                b.diagnostic("INCOMPLETE_TRACE",ex.toString(),origin);
                b.blocked.addAll(List.of("CD","QCC","QO","QUS","QUC","QRA","RP","QD"));
            }
        }
        metrics.finish();
        patterns.finish();
        rules.evaluate();
        return b.finish(revision);
    }
}
