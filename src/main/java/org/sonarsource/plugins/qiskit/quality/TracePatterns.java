package org.sonarsource.plugins.qiskit.quality;

import java.math.BigDecimal;
import java.util.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Node;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import static org.sonarsource.plugins.qiskit.quality.DuplicationMetrics.Op;
import static org.sonarsource.plugins.qiskit.quality.RuleEngine.Rule.*;
import static org.sonarsource.plugins.qiskit.quality.AssessmentBuilder.site;

/** QCR09/10 are pattern evidence, never IRQ opportunities. */
final class TracePatterns {
    private final AssessmentBuilder b;
    private final List<DuplicationMetrics.Counts> duplicates=new ArrayList<>();
    private int candidates,configurable,demonstrated;
    private boolean rpComplete=true;

    TracePatterns(AssessmentBuilder b) { this.b=b; }

    static String numeric(Value v) {
        // Keep exact, named multiples of pi. Unsupported symbolic arithmetic remains unknown.
        if (v.type==Type.IMPORT && Set.of("numpy.pi","math.pi").contains(v.name)) return "pi:1";
        if (v.type==Type.SYMBOL && v.members.size()==1 && v.name.equals("-")) {
            Value operand=v.members.get(0);
            if (operand.type==Type.SYMBOL) return null;
            String value=numeric(operand);
            if (value==null) return null;
            return value.startsWith("pi:") ? "pi:-1" : PatternNormalizer.canonical("num:-"+value.substring(4));
        }
        if (v.type==Type.SYMBOL && v.name.equals("/") && v.members.size()==2) {
            Value numerator=v.members.get(0), divisor=v.members.get(1);
            if (divisor.type!=Type.INTEGER || divisor.number.getAsInt()<=0 ||
                numerator.type==Type.SYMBOL && !numerator.name.equals("-")) return null;
            String a=numeric(numerator);
            if (a==null || !a.startsWith("pi:")) return null;
            return divisor.number.getAsInt()==1 ? a : a+"/"+divisor.number.getAsInt();
        }
        if (v.type!=Type.INTEGER && v.type!=Type.LITERAL) return null;
        if (v.name.length()>128) return null;
        try {
            BigDecimal number=new BigDecimal(v.name);
            if (Math.abs((long)number.scale())>256) return null;
            return PatternNormalizer.canonical("num:"+v.name);
        } catch (NumberFormatException invalid) { return null; }
    }

    void accept(CircuitTrace trace) {
        List<List<Op>> segments=new ArrayList<>();
        Map<String,Node> sites=new HashMap<>();
        String instance=null;
        Invocation previous=null;
        String lastCondition=null;
        long incorporations=0;
        boolean complete=trace.complete;
        for (var event:trace.events) {
            if (event.incorporation() || event.call.action==Action.BARRIER) {
                if (event.incorporation()) {
                    incorporations++;
                    // Unexpanded definitions cannot demonstrate absence of matches.
                    complete=false;
                }
                instance=null;
                continue;
            }
            String condition="";
            if (event.control!=null) {
                var control=event.control;
                List<Value> test=control.name.equals("c_if") ? control.positional : control.positional.get(0).members;
                if (test.size()!=2 || test.get(1).type!=Type.INTEGER) complete=false;
                else condition=control.name+":"+new TreeSet<>(event.reads)+":"+test.get(1).name+":"+event.call.alternative();
            }
            boolean attached=event.control!=null && event.control.name.equals("c_if");
            if (!event.instance.equals(instance) || !condition.equals(lastCondition)
                    || (!attached && event.control!=previous)) {
                segments.add(new ArrayList<>());
                instance=event.instance;
                previous=event.control;
                lastCondition=condition;
            }
            List<String> params=new ArrayList<>();
            for (Value v:event.parameters) {
                String p=numeric(v);
                if (p==null) complete=false;
                else params.add(p);
            }
            Node n=event.call.site;
            sites.put(event.id,n);
            segments.get(segments.size()-1).add(new Op(event.id,site(n),event.call.name,condition,
                event.q,event.writes,params,true));
        }
        var matches=new LinkedHashMap<List<Op>,Boolean>();
        Map<String,String> partner=new HashMap<>();
        var qd=DuplicationMetrics.measure(segments,incorporations,complete,matches,partner);
        duplicates.add(qd);
        Node origin=trace.circuit.origin;
        String scope=trace.circuit.name;
        if (qd.complete) {
            b.raw("QD","NPC_Q",scope,origin,qd.windows);
            b.raw("QD","NPD_Q",scope,origin,qd.duplicated);
            b.raw("QD","OPT_Q",scope,origin,qd.operations);
            b.raw("QD","OPD_Q",scope,origin,qd.covered);
            b.raw("QD","RPD_Q",scope,origin,qd.duplicated,qd.windows);
            b.raw("QD","ROD_Q",scope,origin,qd.covered,qd.operations);
            matches.forEach((ops,matched)->{
                Node n=sites.get(ops.get(0).id);
                String start=ops.get(0).id;
                b.row("QD","window",start,"OBSERVED","","",site(n),
                    "events="+start+","+ops.get(1).id+","+ops.get(2).id+
                    " witness="+partner.getOrDefault(start,"none")+" signature="+PatternNormalizer.key(ops,true));
                b.rule(new RuleEngine.Observation(QCR09,ops.get(0).id,b.owners.get(n),
                    matched?RuleEngine.State.VIOLATION:RuleEngine.State.COMPLIANT,"Three-operation window"),
                    n,sites.get(ops.get(1).id),sites.get(ops.get(2).id));
            });
        } else b.rule(new RuleEngine.Observation(QCR09,scope,b.owners.get(origin),
            RuleEngine.State.UNRESOLVED,"Incomplete windows"),origin);
        var patterns=MaximalPatternDetector.detect(segments,complete);
        if (!patterns.complete) {
            rpComplete=false;
            b.rule(new RuleEngine.Observation(QCR10,scope,b.owners.get(origin),
                RuleEngine.State.UNRESOLVED,"Incomplete patterns"),origin);
            return;
        }
        Map<MaximalPatternDetector.Candidate,String> names=new IdentityHashMap<>();
        for (var candidate:patterns.candidates) {
            Map<List<String>,Set<String>> implementations=new LinkedHashMap<>();
            List<Node> nodes=new ArrayList<>();
            for (var occurrence:candidate.occurrences) {
                List<String> definition=new ArrayList<>();
                for (Op op:segments.get(occurrence.segment).subList(occurrence.start,occurrence.end)) {
                    definition.add(op.site);
                    nodes.add(sites.get(op.id));
                }
                implementations.computeIfAbsent(definition,k->new HashSet<>()).add(occurrence.exact.toString());
            }
            // Only repeated, identical defining sites with distinct values prove configurability.
            Map<String,Set<String>> configs=new LinkedHashMap<>();
            implementations.forEach((k,v)->{ if (v.size()>1) configs.put(k.toString(),v); });
            String id=scope+"/pattern/"+candidates++;
            names.put(candidate,id);
            for (var occurrence:candidate.occurrences)
                interval(id,occurrence,segments,sites,"candidate");
            configs.forEach((impl,values)->{
                for (String value:new TreeSet<>(values))
                    b.row("RP","configuration",id,"OBSERVED","","",site(origin),impl+" = "+value);
            });
            int best=configs.values().stream().mapToInt(Set::size).max().orElse(0);
            Node n=nodes.remove(0);
            if (!configs.isEmpty()) b.raw("RP","NCONF",id,n,best);
            else b.row("RP","NCONF",id,"NOT_APPLICABLE","","",site(n),"No demonstrated implementation");
            if (!configs.isEmpty()) configurable++;
            if (best>=2) demonstrated++;
            implementations.forEach((sitesKey,values)->b.raw("RP","observedValues",id+"|"+sitesKey,n,values.size()));
            b.rule(new RuleEngine.Observation(QCR10,id,b.owners.get(n),
                RuleEngine.State.OBSERVED,
                configs.isEmpty()?"No demonstrated implementation":"Configurations="+best),n,nodes.toArray(Node[]::new));
        }
        patterns.excluded.forEach((small,larger)->{
            for (var o:small.occurrences) interval(names.get(larger),o,segments,sites,"contained");
        });
    }

    private void interval(String id,MaximalPatternDetector.Occurrence o,List<List<Op>> segments,
                          Map<String,Node> sites,String key) {
        List<Op> slice=segments.get(o.segment).subList(o.start,o.end);
        Op first=slice.get(0);
        b.row("RP",key,id,"OBSERVED","","",site(sites.get(first.id)),
            first.id+".."+slice.get(slice.size()-1).id+" "+o.exact);
    }

    void finish() {
        var count=DuplicationMetrics.aggregate(duplicates);
        if (!count.complete) b.blocked.add("QD");
        if (!rpComplete) b.blocked.add("RP");
        if (rpComplete && !b.program.circuits.isEmpty()) {
            Node n=b.program.circuits.get(0).origin;
            b.raw("RP","NCPA","selection",n,candidates);
            b.raw("RP","NCPR","selection",n,configurable);
            b.raw("RP","NCPD","selection",n,demonstrated);
            b.raw("RP","RSC_PARAM","selection",n,configurable,candidates);
            b.raw("RP","RPR","selection",n,demonstrated,configurable);
            b.raw("RP","demonstrated_share","selection",n,demonstrated,candidates);
        }
    }
}
