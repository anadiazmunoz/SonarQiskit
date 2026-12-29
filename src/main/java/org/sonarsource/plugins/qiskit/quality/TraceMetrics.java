package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Node;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Action.*;
import static org.sonarsource.plugins.qiskit.quality.ModularityMetrics.*;
import static org.sonarsource.plugins.qiskit.quality.CircuitTrace.Event;

/** CD and QCC use the effective circuit. QUS counts the local incorporation boundary. */
final class TraceMetrics {
    private final AssessmentBuilder b;
    private final List<Instance> instances = new ArrayList<>();
    private final List<Resource> resources = new ArrayList<>();
    private final List<Interaction> links = new ArrayList<>();
    private final Map<String,Node> origins = new HashMap<>();
    private final Map<String,Node> resourceOrigins = new HashMap<>();
    private final Map<String,Invocation> callers = new HashMap<>();
    private long neighborPairs;
    private boolean modular = true;

    TraceMetrics(AssessmentBuilder b) {
        this.b=b;
        int index=0;
        for (Invocation call:b.program.calls) {
            index++;
            if (call.definition.isPresent())
                callers.put(call.definition.get().name+"#"+index,call);
        }
    }

    void accept(CircuitTrace t) {
        if (!t.complete) {
            modular=false;
            b.blocked.addAll(List.of("CD","QCC","QO"));
            return;
        }
        local(t);
        if (t.events.stream().anyMatch(Event::incorporation)) {
            b.blocked.addAll(List.of("CD","QCC","QO"));
            b.diagnostic("COMPOSITE","Unexpanded composite",t.circuit.origin);
            return;
        }
        List<FlowMetrics.Step> flow = new ArrayList<>();
        List<Observability.Step> observed = new ArrayList<>();
        for (int i=0;i<t.events.size();) {
            Event head=t.events.get(i);
            List<FlowMetrics.Step> yes=new ArrayList<>(), no=new ArrayList<>();
            List<Observability.Step> yesObs=new ArrayList<>(), noObs=new ArrayList<>();
            do {
                Event e=t.events.get(i++);
                addStep(e,e.call.alternative()?no:yes,e.call.alternative()?noObs:yesObs);
            } while (head.control!=null && i<t.events.size() && t.events.get(i).control==head.control);
            if (head.control==null || head.control.name.equals("c_if")) {
                flow.addAll(yes);
                observed.addAll(yesObs);
            } else {
                flow.add(new FlowMetrics.Decision(head.reads,List.of(yes,no)));
                observed.add(new Observability.Choice(List.of(yesObs,noObs)));
            }
        }
        summarize(t,flow,observed);
    }

    private void addStep(Event e,List<FlowMetrics.Step> flow,List<Observability.Step> observed) {
            boolean gate=e.call.action==GATE, barrier=e.call.action==BARRIER;
            var kind = gate ? DependencyMetrics.Kind.GATE : barrier ? DependencyMetrics.Kind.BARRIER :
                DependencyMetrics.Kind.NONUNITARY;
            boolean unconditional=e.reads.isEmpty();
            var step = new FlowMetrics.Instruction(new DependencyMetrics.Op(kind,Set.copyOf(e.q),
                e.control!=null && e.control.name.equals("c_if") ? e.reads : Set.of(),Set.copyOf(e.writes),e.controls));
            var event = new Observability.Op(e.id,e.call.action==MEASURE ? Observability.Kind.MEASURE :
                barrier ? Observability.Kind.BARRIER : Observability.Kind.OPERATION,
                Set.copyOf(e.q),e.reads,Set.copyOf(e.writes),unconditional);
            flow.add(step);
            observed.add(event);
    }

    private void summarize(CircuitTrace t,List<FlowMetrics.Step> flow,List<Observability.Step> observed) {
        String id=t.circuit.name;
        Node site=t.circuit.origin;
        var graph=FlowMetrics.measure(flow);
        var d=graph.metrics;
        // Walk branches in the same order used by FlowMetrics.
        int node=0;
        for (int i=0;i<t.events.size();) {
            Event head=t.events.get(i);
            if (head.control!=null && !head.control.name.equals("c_if"))
                b.row("QCC","node",id,"OBSERVED",node++,"",AssessmentBuilder.site(head.control.site),"decision");
            do {
                Event event=t.events.get(i++);
                if (event.call.action!=BARRIER)
                    b.row("QCC","node",id,"OBSERVED",node++,"",AssessmentBuilder.site(event.call.site),event.id);
            } while (head.control!=null && i<t.events.size() && t.events.get(i).control==head.control);
        }
        if (node!=d.nodes) throw new IllegalArgumentException("Unmapped graph node");
        for (long edge:new TreeSet<>(graph.edges))
            b.row("QCC","edge",id,"OBSERVED","","",AssessmentBuilder.site(site),
                (edge>>>32)+"->"+(edge & 0xffffffffL));
        if(graph.parallelLayers==0 || t.events.stream().noneMatch(e->e.control!=null && !e.control.name.equals("c_if")))
            b.raw("CD","parallel_layers",id,site,graph.parallelLayers);
        b.raw("CD","CD",id,site,d.depth);
        b.raw("QCC","N",id,site,d.nodes);
        b.raw("QCC","E",id,site,d.edges);
        b.raw("QCC","P",id,site,d.components);
        b.raw("QCC","C",id,site,d.controls);
        if (d.nodes>0) {
            b.raw("QCC","IGDQ",id,site,d.index);
        }
        var o=Observability.measure(observed);
        for (String resource:new TreeSet<>(o.used))
            b.row("QO","used_qubit",id,"OBSERVED","","",AssessmentBuilder.site(site),resource);
        for (String resource:new TreeSet<>(o.retained))
            b.row("QO","retained_qubit",id,"OBSERVED","","",AssessmentBuilder.site(site),resource);
        for (String event:new TreeSet<>(o.intermediate))
            b.row("QO","intermediate",id,"OBSERVED","","",AssessmentBuilder.site(site),event);
        for (String event:new TreeSet<>(o.postMeasurement))
            b.row("QO","post_measurement",id,"OBSERVED","","",AssessmentBuilder.site(site),event);
        b.raw("QO","NMI",id,site,o.intermediate.size());
        b.raw("QO","NODM",id,site,o.postMeasurement.size());
        b.raw("QO","NREC",id,site,o.used.size());
        b.raw("QO","NQ_MFIN",id,site,o.retained.size());
        b.raw("QO","QO",id,site,o.retained.size(),o.used.size());
    }

    private void local(CircuitTrace t) {
        Map<String,List<Event>> byInstance = new LinkedHashMap<>();
        Map<String,Set<String>> users = new LinkedHashMap<>();
        Set<String> implicit = new HashSet<>();
        for (Event e:t.events) {
            byInstance.computeIfAbsent(e.instance,k->new ArrayList<>()).add(e);
            if (e.call.action==BARRIER) continue;
            origins.put(e.unit,e.call.site);
            Invocation invocation=callers.get(e.call.caller);
            boolean captured = invocation!=null && !invocation.positional.contains(t.circuit)
                && !invocation.keywords.containsValue(t.circuit);
            for (String q:e.q) {
                users.computeIfAbsent(q,k->new TreeSet<>()).add(e.unit);
                if (captured) implicit.add(q);
                resourceOrigins.put(t.circuit.name+":"+q,e.call.site);
            }
            if (e.incorporation()) modular=false;
        }
        // Bound the quadratic expansion of resource-sharing neighbors across the selection.
        for (Set<String> group:users.values()) {
            neighborPairs+=(long)group.size()*group.size();
            if (neighborPairs>500_000) {
                modular=false;
                b.blocked.addAll(List.of("QUS","QUC","QRA"));
                b.diagnostic("LIMIT","Resource interaction budget",t.circuit.origin);
                return;
            }
        }
        Set<String> units = new HashSet<>();
        byInstance.values().removeIf(es->es.stream().allMatch(e->e.call.action==BARRIER));
        for (List<Event> events:byInstance.values()) units.add(events.get(0).unit);
        for (List<Event> events:byInstance.values()) {
            Event first=events.get(0);
            Set<String> external=new HashSet<>();
            List<FlowMetrics.Step> local=new ArrayList<>();
            for (Event e:events) {
                if (e.call.action==BARRIER) continue;
                if (e.q.stream().anyMatch(q->users.get(q).size()>1) || e.incorporation()) external.add(e.id);
                if (e.q.isEmpty()) { modular=false; continue; }

            }
            for (int i=0;i<events.size();) {
                Event head=events.get(i);
                List<FlowMetrics.Step> yes=new ArrayList<>(), no=new ArrayList<>();
                do {
                    Event e=events.get(i++);
                    if (e.q.isEmpty()) continue;
                    (e.call.alternative()?no:yes).add(new FlowMetrics.Instruction(
                        new DependencyMetrics.Op(e.call.action==BARRIER ? DependencyMetrics.Kind.BARRIER :
                            DependencyMetrics.Kind.GATE,Set.copyOf(e.q),
                            e.control!=null && e.control.name.equals("c_if") ? e.reads : Set.of(),Set.copyOf(e.writes),Set.of())));
                } while (head.control!=null && i<events.size() && events.get(i).control==head.control);
                if (head.control==null || head.control.name.equals("c_if")) local.addAll(yes);
                else local.add(new FlowMetrics.Decision(head.reads,List.of(yes,no)));
            }
            instances.add(new Instance(first.unit,t.circuit.name+":"+first.instance,
                (int)events.stream().filter(e->e.call.action!=BARRIER).count(),FlowMetrics.measure(local).metrics.depth,external));
            Invocation parent=callers.get(first.call.caller);
            if (parent!=null) {
                String caller=b.owners.get(parent.site)+"|"+AssessmentBuilder.site(t.circuit.origin);
                if (units.contains(caller)) links.add(new Interaction(caller,first.unit));
            }
        }
        users.forEach((q,u)->resources.add(new Resource(t.circuit.name+":"+q,u,u.size()>1 && implicit.contains(q))));
    }

    void finish() {
        if (!modular) b.blocked.addAll(List.of("QUS","QUC","QRA"));
        Map<String,long[]> totals=new TreeMap<>();
        Map<String,Set<String>> constructionUnits=new HashMap<>();
        Map<String,String> construction=new HashMap<>();
        for (Instance i:instances) {
            Node n=origins.get(i.unit);
            String circuit=i.id.substring(0,i.id.indexOf(':'));
            construction.put(i.unit,circuit);
            constructionUnits.computeIfAbsent(circuit,k->new HashSet<>()).add(i.unit);
            String key=i.unit+"|"+i.id;
            b.row("QUS","instance",key,"OBSERVED","","",AssessmentBuilder.site(n),i.unit);
            b.row("QUC","construction",i.unit,"OBSERVED","","",AssessmentBuilder.site(n),circuit);
            b.raw("QUC","NPE_instance",key,n,i.externalSites.size());
            b.raw("QUC","NOPSLOCAL_instance",key,n,i.operations);
            b.raw("QUS","O",key,n,i.operations);
            b.raw("QUS","D",key,n,i.depth);
            long[] counts=totals.computeIfAbsent(i.unit,k->new long[2]);
            counts[0]+=i.externalSites.size();
            counts[1]+=i.operations;
            for (String site:new TreeSet<>(i.externalSites)) b.raw("QUC","external",key+"|"+site,n,1);
        }
        Map<String,Set<String>> adjacency=new HashMap<>();
        for (Interaction link:links) {
            adjacency.computeIfAbsent(link.a,k->new TreeSet<>()).add(link.b);
            adjacency.computeIfAbsent(link.b,k->new TreeSet<>()).add(link.a);
        }
        for (Resource r:resources) for (String u:r.units)
            adjacency.computeIfAbsent(u,k->new TreeSet<>()).addAll(r.units);
        totals.forEach((unit,c)->{
            Node n=origins.get(unit);
            Set<String> neighbors=adjacency.getOrDefault(unit,new TreeSet<>());
            neighbors.remove(unit);
            for (String other:neighbors) b.raw("QUC","neighbor",unit+"|"+other,n,1);
            int population=constructionUnits.get(construction.get(unit)).size();
            b.raw("QUC","NUFQ",unit,n,population);
            b.raw("QUC","NPI",unit,n,neighbors.size());
            b.raw("QUC","NPE",unit,n,c[0]);
            b.raw("QUC","NOPSLOCAL",unit,n,c[1]);
            b.raw("QUC","RPE",unit,n,c[0],c[1]);
            b.raw("QUC","DGI",unit,n,neighbors.size(),population-1);
        });
        for (Resource r:resources) {
            Node n=resourceOrigins.get(r.id);
            b.raw("QRA","implicit",r.id,n,r.implicit?1:0);
            b.raw("QRA","unit_count",r.id,n,r.units.size());
            for (String u:new TreeSet<>(r.units))
                b.row("QRA","membership",r.id,"OBSERVED","","",AssessmentBuilder.site(n),u);
            for (String u:new TreeSet<>(r.units)) b.raw("QRA","member",r.id+"|"+u,n,1);
        }
    }
}
