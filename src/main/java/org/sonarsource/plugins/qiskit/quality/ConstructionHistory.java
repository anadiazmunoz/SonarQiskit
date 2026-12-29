package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Action.*;
import static org.sonarsource.plugins.qiskit.quality.AssessmentBuilder.site;
import static org.sonarsource.plugins.qiskit.quality.CircuitTrace.Event;

/** Freeze source occurrences at the call site. Never replay subsequent mutations. */
final class ConstructionHistory {
    private final Map<Value,CircuitTrace> traces;
    private final AssessmentBuilder b;
    private int budget=100000;

    ConstructionHistory(Map<Value,CircuitTrace> traces,AssessmentBuilder b) {
        this.traces=traces;
        this.b=b;
    }

    void accept(CircuitTrace original,Invocation call) {
        if (call.action!=COMPOSE && call.action!=TRANSFORM) {
            original.add(call,b);
            return;
        }
        CircuitTrace target=call.result().map(traces::get).orElse(original);
        try {
            if (call.decision().isPresent() || !original.complete || !target.complete)
                throw new IllegalArgumentException("Unresolved source or transformation");
            if (target!=original) {
                transfer(original,target,call,original.declared,original.classical);
                // Template, source-level and instance populations must not be multiplied by copies.
                b.blocked.addAll(List.of("IRQ_ANALIZ","QUS","QUC","QRA","RP","QD"));
                b.row("history","snapshot",target.circuit.name,"OBSERVED","","",site(call.site),original.circuit.name);
            }
            if (call.action==COMPOSE) compose(target,call);
            else if (call.name.equals("assign_parameters")) bind(target,call);
            else if (!call.name.equals("copy")) throw new IllegalArgumentException("Unsupported transformation");
        } catch (IllegalArgumentException ex) {
            target.complete=false;
            b.diagnostic("DERIVATION",ex.getMessage(),call.site);
        }
    }

    private void compose(CircuitTrace target,Invocation op) {
        Value component=op.positional.isEmpty()?op.keywords.get("other"):op.positional.get(0);
        CircuitTrace child=traces.get(component);
        Value flag=op.keywords.get("inplace");
        if (child==null || child==target || !child.complete || op.positional.size()>3 ||
            !Set.of("other","qubits","clbits","inplace").containsAll(op.keywords.keySet()) ||
            flag!=null && flag.type!=Type.INTEGER)
            throw new IllegalArgumentException("Composition type, mode or source unresolved");
        List<String> q=new ArrayList<>(), c=new ArrayList<>();
        for (Value v:op.operands()) {
            Value first=v.type==Type.SEQUENCE && !v.members.isEmpty()?v.members.get(0):v;
            CircuitTrace.flatten(v,first.type==Type.BIT || first.type==Type.CLASSICAL?c:q);
        }
        if (q.isEmpty() && !op.keywords.containsKey("qubits") && op.positional.size()<2)
            q.addAll(target.declared.subList(0,Math.min(target.declared.size(),child.declared.size())));
        if (c.isEmpty() && !op.keywords.containsKey("clbits") && op.positional.size()<3)
            c.addAll(target.classical.subList(0,Math.min(target.classical.size(),child.classical.size())));
        if (!target.declared.containsAll(q) || !target.classical.containsAll(c))
            throw new IllegalArgumentException("Foreign resource");
        transfer(child,target,op,q,c);
        b.row("history","compose",target.circuit.name,"OBSERVED","","",site(op.site),
            child.circuit.name+" q="+q+" c="+c);
        b.blocked.addAll(List.of("IRQ_ANALIZ","QUS","QUC","QRA","QD","RP"));
        b.diagnostic("BOUNDARY","Effective graph only. Local composition boundary requires separate inventory",op.site);
    }

    private void transfer(CircuitTrace src,CircuitTrace dst,Invocation op,List<String> q,List<String> c) {
        Map<String,String> mapping=new HashMap<>();
        map(src.declared,q,mapping);
        map(src.classical,c,mapping);
        if (dst.events.size()+src.events.size()>CircuitTrace.LIMIT) throw new IllegalArgumentException("Expansion limit");
        for (Event e:src.events) {
            budget-=1+e.q.size()+e.writes.size();
            if (budget<0 || e.control!=null || e.incorporation() || e.call.name.equals("measure_all"))
                throw new IllegalArgumentException("Unsupported nested region or expansion limit");
            List<String> qs=new ArrayList<>(),cs=new ArrayList<>();
            for (String id:e.q) qs.add(mapping.get(id));
            for (String id:e.writes) cs.add(mapping.get(id));
            if (qs.contains(null) || cs.contains(null)) throw new IllegalArgumentException("Missing operand mapping");
            Event copy=new Event(e.call,dst.circuit.name+":"+dst.events.size(),
                b.owners.get(e.call.site)+"|"+site(dst.circuit.origin),qs,cs);
            copy.parameters=e.parameters;
            dst.events.add(copy);
            b.row("history","origin",copy.id,"OBSERVED","","",site(op.site),e.id);
        }
    }

    private void map(List<String> from,List<String> to,Map<String,String> result) {
        if (from.size()!=to.size() || new HashSet<>(to).size()!=to.size())
            throw new IllegalArgumentException("Non-bijective operand mapping");
        for (int i=0;i<from.size();i++) result.put(from.get(i),to.get(i));
    }

    private void bind(CircuitTrace target,Invocation op) {
        Value flag=op.keywords.get("inplace");
        if (op.positional.size()!=1 || op.positional.get(0).type!=Type.MAPPING ||
            !Set.of("inplace").containsAll(op.keywords.keySet()) || flag!=null && flag.type!=Type.INTEGER)
            throw new IllegalArgumentException("Unknown parameter binding mode");
        var pairs=op.positional.get(0).members;
        Map<Value,Value> values=new IdentityHashMap<>();
        for (int i=0;i<pairs.size();i+=2) {
            Value key=pairs.get(i), value=pairs.get(i+1);
            if (key.type!=Type.SYMBOL || !key.name.equals("Parameter") || TracePatterns.numeric(value)==null ||
                values.put(key,value)!=null) throw new IllegalArgumentException("Unsupported binding");
        }
        Set<Value> used=new HashSet<>();
        for (Event event:target.events) {
            if (--budget<0) throw new IllegalArgumentException("Binding limit");
            List<Value> actual=new ArrayList<>();
            for (Value parameter:event.parameters) {
                if (values.containsKey(parameter)) {
                    used.add(parameter);
                    Value value=values.get(parameter);
                    b.row("history","binding",event.id,"OBSERVED","","",site(op.site),
                        site(parameter.origin)+"="+TracePatterns.numeric(value));
                    actual.add(value);
                } else actual.add(parameter);
            }
            event.parameters=List.copyOf(actual);
        }
        if (used.size()!=values.size()) throw new IllegalArgumentException("Unmatched parameter");
    }
}
