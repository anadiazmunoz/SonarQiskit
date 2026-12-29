package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.QualityAnalyzer.Fact.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Node;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import org.sonarsource.plugins.qiskit.quality.ModifiabilityRules.*;
import static org.sonarsource.plugins.qiskit.quality.AssessmentBuilder.site;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.Rule.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Action.*;
import static org.sonarsource.plugins.qiskit.quality.ReuseTestabilityRules.Truth.*;

/** Rule opportunities are independent of any Sonar quality profile. */
final class IrRules {
    private final AssessmentBuilder b;
    private final QualityAnalyzer.Context context;
    private final Map<Value,Truth> optimized = new IdentityHashMap<>();
    private final Map<Value,List<Invocation>> uses = new LinkedHashMap<>();
    private final Map<Value,Value> simulatorSeeds = new IdentityHashMap<>();

    private final QualityAnalyzer.Review review;

    private ReuseTestabilityRules.Truth fact(Node n,QualityAnalyzer.Fact key) {
        Boolean value=review==null ? null : review.lookup(key,site(n));
        return value==null ? UNKNOWN : value ? YES : NO;
    }

    IrRules(AssessmentBuilder b,QualityAnalyzer.Context context,QualityAnalyzer.Review review) {
        this.review=review;
        this.b=b;
        this.context=context;
    }

    private static AnalysabilityRules.Truth truth(boolean value) {
        return value ? AnalysabilityRules.Truth.YES : AnalysabilityRules.Truth.NO;
    }

    void trace(CircuitTrace t) {
        var trace=new AnalysabilityRules.Trace();
        Set<String> used=new HashSet<>();
        if (!t.complete) b.blocked.add("IRQ_ANALIZ");
        Set<String> conditional=new HashSet<>();
        for (var e:t.events) {
            if (e.call.action==BARRIER) continue;
            used.addAll(e.q);
            Node n=e.call.site;
            if (e.incorporation()) b.blocked.add("IRQ_ANALIZ");
            if (e.control!=null) {
                conditional.addAll(e.q);
            }
            if (e.call.action==MEASURE) {
                String q=e.q.get(0);
                if (conditional.contains(q) || !t.complete)
                    b.rule(AnalysabilityRules.measurement(e.id,b.owners.get(n),AnalysabilityRules.Truth.UNKNOWN,q),n);
                else b.rule(trace.measure(e.id,b.owners.get(n),q,q),n);
            } else {
                var changes = e.call.name.equals("id") || e.call.name.equals("i") ? truth(false) :
                    Set.of("x","y","h","reset","initialize").contains(e.call.name) ?
                    truth(true) : AnalysabilityRules.Truth.UNKNOWN;
                for (String q:e.q) trace.stateChange(q,changes);
            }
        }
        t.existingClassical.forEach((op,existing)->{
            if (!t.complete) {
                b.rule(AnalysabilityRules.measureAll(site(op.site),b.owners.get(op.site),
                    AnalysabilityRules.Truth.UNKNOWN,AnalysabilityRules.Truth.UNKNOWN,"Unresolved measure_all"),op.site);
                return;
            }
            Value add=op.keywords.get("add_bits");
            b.rule(AnalysabilityRules.measureAll(site(op.site),b.owners.get(op.site),truth(existing),
                add==null ? truth(true) : add.type==Type.INTEGER ? truth(add.number.getAsInt()!=0) :
                AnalysabilityRules.Truth.UNKNOWN,"measure_all"),op.site);
        });
        if (t.widthKnown) for (String q:t.declared) {
            Node n=t.circuit.origin;
            for (Value register:t.circuit.members)
                if (q.startsWith(register.name+"[")) { n=register.origin; break; }
            b.rule(AnalysabilityRules.declaredQubit(t.circuit.name+"/"+q,b.owners.get(n),
                t.complete ? truth(used.contains(q)) : AnalysabilityRules.Truth.UNKNOWN,q),n);
        }
    }

    private ApiEvidence api(String path) {
        ApiEvidence supplied=context.catalog.get(path);
        if (supplied!=null && supplied.symbol.equals(path)) return supplied;
        String doc=ModelConfig.REMOVED.get(path);
        if (doc!=null && (context.historicalRemovals || path.equals("qiskit.circuit.InstructionSet.c_if")))
            return new ApiEvidence(path,ModelConfig.API,doc,Visibility.UNKNOWN,Lifecycle.REMOVED,Truth.UNKNOWN);
        return new ApiEvidence(path,ModelConfig.API,"",Visibility.UNKNOWN,Lifecycle.UNKNOWN,Truth.UNKNOWN);
    }

    private void reference(String path,Node n) {
        ApiEvidence evidence=api(path);
        if (!context.catalog.containsKey(path) && evidence.lifecycle==Lifecycle.REMOVED)
            b.row("metadata","api_removal",path,"CONTEXT","","",site(n),
                evidence.version+" "+evidence.lifecycle+" "+evidence.documentation);
        b.rule(ModifiabilityRules.reference(site(n),b.owners.get(n),path,Truth.YES,ModelConfig.API,evidence),n);
    }

    private void imports(Node n) {
        if (n.kind==Kind.IMPORT) importSite(n);
        else n.children.forEach(this::imports);
    }

    private void importSite(Node n) {
        List<ApiEvidence> symbols=new ArrayList<>();
        if (n.value.startsWith("from") && !n.children.isEmpty()) {
            String symbol=n.child(0).last().value;
            if (qiskit(symbol)) reference(symbol.substring(0,symbol.lastIndexOf('.')),n);
        }
        for (Node binding:n.children) {
            String path=binding.last().value;
            if (!qiskit(path)) {
                if (path.equals("qiskit_aer") || path.startsWith("qiskit_aer."))
                    b.row("metadata","separate_dependency",path,"UNRESOLVED","","",site(binding),"Qiskit Aer version required");
                continue;
            }
            symbols.add(api(path));
            reference(path,binding);
        }
        if (!symbols.isEmpty())
            b.rule(ModifiabilityRules.imports(site(n),b.owners.get(n),symbols.stream().map(a->a.symbol).collect(java.util.stream.Collectors.joining(",")),Truth.YES,ModelConfig.API,symbols),n);
    }

    private static boolean qiskit(String path) {
        return path.equals("qiskit") || path.startsWith("qiskit.");
    }

    private void incorporation(Invocation op) {
        Node n=op.site;
        String owner=b.owners.get(n);
        Value component=op.positional.isEmpty()?op.keywords.get(op.action==APPEND?"instruction":"other"):op.positional.get(0);
        if (op.action==APPEND) {
            var kind = component==null ? ModularityRules.ObjectKind.UNKNOWN :
                component.type==Type.CIRCUIT ? ModularityRules.ObjectKind.CIRCUIT :
                component.type==Type.INSTRUCTION ? ModularityRules.ObjectKind.VALID_ATOMIC_INSTRUCTION :
                ModularityRules.ObjectKind.UNKNOWN;
            b.rule(ModularityRules.incorporation(site(n),owner,op.name,ModularityRules.Truth.YES,
                kind,ModularityRules.Truth.valueOf(fact(n,STRUCTURAL_INTEGRATION).name())),n);
        } else {
            Value flag=op.keywords.get("inplace");
            var inplace=flag==null ? (op.positional.size()>4 ? ModularityRules.Truth.UNKNOWN : ModularityRules.Truth.NO)
                : flag.type!=Type.INTEGER ? ModularityRules.Truth.UNKNOWN :
                flag.number.getAsInt()!=0 ? ModularityRules.Truth.YES : ModularityRules.Truth.NO;
            boolean discarded=b.parents.get(n).kind==Kind.STATEMENT;
            b.rule(ModularityRules.composition(site(n),owner,op.name,
                component==null || component.type==Type.UNKNOWN ? ModularityRules.Truth.UNKNOWN :
                ModularityRules.Truth.YES,inplace,
                discarded ? ModularityRules.Truth.NO : ModularityRules.Truth.YES),n);
        }
        if (component==null || component.type==Type.UNKNOWN) b.blocked.add("IRQ_REUT");
        else if (component.type==Type.CIRCUIT || component.type==Type.INSTRUCTION && !component.members.isEmpty())
            uses.computeIfAbsent(component,k->new ArrayList<>()).add(op);
    }

    private void seed(Invocation op,ReuseTestabilityRules.Seed mechanism,Value seed) {
        Node n=op.site;
        var scope=context.reproducibility?YES:NO;
        var required=context.requiredSeeds.contains(mechanism)?YES:NO;
        var controls=seed==null || seed.name.equals("None") ? NO : seed.type==Type.INTEGER ? YES : UNKNOWN;
        b.rule(ReuseTestabilityRules.seed(site(n),b.owners.get(n),op.name,mechanism,scope,required,controls),n);
    }

    private void operation(Invocation op) {
        Node n=op.site;
        Value receiver=op.receiver.orElse(null);
        if (op.action==TRANSPILE) {
            Value level=op.keywords.get("optimization_level");
            Truth levelThree=level==null || level.type!=Type.INTEGER ? Truth.UNKNOWN :
                level.number.getAsInt()==3 ? Truth.YES : Truth.NO;
            op.result().ifPresent(v->optimized.put(v,levelThree));
            seed(op,ReuseTestabilityRules.Seed.TRANSPILER,op.keywords.get("seed_transpiler"));
        }
        if (op.action==CONFIGURE && op.keywords.containsKey("seed_simulator")) {
            Value backend=op.name.equals("set_options") ? receiver : op.result().orElse(null);
            if (backend!=null) simulatorSeeds.put(backend,op.keywords.get("seed_simulator"));
        }
        if (op.action==EXECUTE)
            seed(op,ReuseTestabilityRules.Seed.SIMULATOR,op.keywords.getOrDefault("seed_simulator",simulatorSeeds.get(receiver)));
        if (op.action==APPEND || op.action==COMPOSE) incorporation(op);
        if (receiver==null || receiver.type!=Type.CIRCUIT) return;
        if (EnumSet.of(GATE,MEASURE,INITIALIZE,RESET,BARRIER,APPEND).contains(op.action)) {
            Truth after=optimized.getOrDefault(receiver,Truth.NO);
            Truth applicable=optimized.containsKey(receiver) ? Truth.YES : Truth.NO;
            Truth gate=op.action==GATE ? Truth.YES : op.action==APPEND ? Truth.UNKNOWN : Truth.NO;
            b.rule(ModifiabilityRules.mutation(site(n),b.owners.get(n),op.name,applicable,
                after==Truth.UNKNOWN ? Truth.UNKNOWN : Truth.YES,after,gate),n);
        }
        if ((op.action==TRANSFORM || op.action==COMPOSE) && optimized.containsKey(receiver))
            op.result().ifPresent(v->optimized.put(v,optimized.getOrDefault(receiver,Truth.NO)));
    }

    private boolean random(Node n) {
        if (n.kind==Kind.CALL) {
            Node target=n.child(0);
            if (target.kind==Kind.ATTRIBUTE && target.child(0).kind==Kind.NAME &&
                "random".equals(moduleSymbols(n).get(target.child(0).value))) return true;
        }
        return n.children.stream().anyMatch(this::random);
    }

    private Map<String,String> moduleSymbols(Node n) {
        Map<String,String> paths=new HashMap<>();
        for (var m:b.program.modules.values()) if (m.source.id.equals(n.span.sourceId))
            m.symbols.forEach((name,value)->{if(value.type==Type.IMPORT) paths.put(name,value.name);});
        return paths;
    }

    private void extension(Node n) {
        if (n.children.size()<3) return;
        Map<String,String> paths=moduleSymbols(n);
        boolean pass=containsPass(n.child(1),paths);
        if (!pass) return;
        var stochastic=fact(n,OBSERVABLE_RANDOMNESS);
        if (stochastic==UNKNOWN && random(n)) stochastic=YES;
        b.rule(ReuseTestabilityRules.stochasticExtension(site(n),b.owners.get(n),n.value,
            YES,stochastic,fact(n,CONFIGURABLE_SEED),fact(n,SEED_CONTROLS_SOURCE)),n);
    }

    private boolean containsPass(Node n,Map<String,String> paths) {
        if (n.kind==Kind.NAME && Set.of("qiskit.transpiler.basepasses.TransformationPass",
            "qiskit.transpiler.basepasses.AnalysisPass").contains(paths.getOrDefault(n.value,""))) return true;
        return n.children.stream().anyMatch(c->containsPass(c,paths));
    }

    void evaluate() {
        // Imports are lexical sites even when their enclosing function is never called.
        for (var module:b.program.modules.values()) module.syntax.root.ifPresent(this::imports);
        for (var op:b.program.calls) {
            Value receiver=op.receiver.orElse(null);
            if (op.definition.isPresent()) continue;
            if (qiskit(op.name)) reference(op.name,op.site);
            else if (receiver!=null && receiver.type==Type.CIRCUIT)
                reference("qiskit.circuit.QuantumCircuit."+op.name,op.site);
            else if (receiver!=null && receiver.type==Type.INSTRUCTION && op.name.equals("c_if"))
                reference("qiskit.circuit.InstructionSet.c_if",op.site);
        }
        for (var op:b.program.operations) operation(op);
        for (Node n:b.program.definitions) if (n.kind==Kind.CLASS) extension(n);
        uses.forEach((v,ops)->{
            int count=(int)ops.stream().map(o->o.site).distinct().count();
            boolean wrapped=v.type==Type.INSTRUCTION;
            b.rule(ReuseTestabilityRules.encapsulation(site(v.origin),b.owners.get(v.origin),v.name,
                YES,count,wrapped?NO:fact(v.origin,COMPOSE_REQUIRED),
                wrapped?NO:fact(v.origin,MODIFIED_BETWEEN_USES),wrapped?YES:NO),v.origin,
                ops.stream().map(o->o.site).toArray(Node[]::new));
        });
    }
}
