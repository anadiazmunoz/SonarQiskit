package org.sonarsource.plugins.qiskit.semantic;

import java.util.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Node;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Type.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.State.PARTIAL;
import static org.sonarsource.plugins.qiskit.semantic.Program.State.RESOLVED;

/** Structural Qiskit vocabulary. No scoring or scientific gate classification. */
final class QuantumModel {
    private static final Set<String> SIMPLE = Set.of("h","x","y","z","s","i","id","sdg","sx","sxdg",
        "t","tdg","cx","cy","cz","ch","cs","csdg","csx","dcx","ecr","swap","iswap","rccx",
        "ccx","toffoli","cswap","fredkin","c3x","c3sx","rc3x","c4x");
    private static final Set<String> SINGLE_PARAM = Set.of("p","rx","ry","rz","cp","crx","cry","crz",
        "cu1","rxx","ryy","rzz","rzx");
    private static final Set<String> OPERANDS = Set.of("qubit","qubits","clbit","cbit","clbits","qargs",
        "cargs","control_qubit","target_qubit","qubit1","qubit2");
    private final Builder out;

    QuantumModel(Builder out) { this.out = out; }

    static boolean knownModule(String path) {
        return path.equals("qiskit") || path.startsWith("qiskit.") || path.equals("qiskit_aer")
            || path.startsWith("qiskit_aer.");
    }

    Action action(Value receiver, String name) {
        if (knownModule(name)) {
            switch (name) {
                case "qiskit.QuantumCircuit": case "qiskit.circuit.QuantumCircuit":
                case "qiskit.QuantumRegister": case "qiskit.circuit.QuantumRegister":
                case "qiskit.ClassicalRegister": case "qiskit.circuit.ClassicalRegister":
                case "qiskit.AncillaRegister": case "qiskit.circuit.AncillaRegister":
                case "qiskit.circuit.library.XGate":
                case "qiskit.circuit.Parameter": case "qiskit.circuit.ParameterVector": return Action.CONSTRUCT;
                case "qiskit.transpile": case "qiskit.compiler.transpile": return Action.TRANSPILE;
                case "qiskit.execute": return Action.EXECUTE;
                case "qiskit_aer.AerSimulator": case "qiskit.Aer.get_backend":
                case "qiskit_aer.Aer.get_backend": return Action.CONFIGURE;
                default: return Action.OTHER;
            }
        }
        if (receiver==null) return Action.OTHER;
        if (receiver.type==BACKEND && name.equals("run")) return Action.EXECUTE;
        if (receiver.type==BACKEND && name.equals("set_options")) return Action.CONFIGURE;
        if (receiver.type==INSTRUCTION && name.equals("c_if")) return Action.CONDITION;
        if (receiver.type!=CIRCUIT) return Action.OTHER;
        switch (name) {
            case "measure": case "measure_all": case "measure_active": return Action.MEASURE;
            case "initialize": return Action.INITIALIZE;
            case "reset": return Action.RESET;
            case "barrier": return Action.BARRIER;
            case "compose": return Action.COMPOSE;
            case "_append": case "append": return Action.APPEND;
            case "to_gate": case "to_instruction": return Action.ENCAPSULATE;
            case "assign_parameters": return Action.TRANSFORM;
            case "inverse": case "decompose": case "reverse_bits": case "copy": return Action.TRANSFORM;
            case "while_loop": case "if_test": case "if_else": return Action.CONDITION;
            case "r": case "u": case "cu": case "cu3": return Action.GATE;
            default: return SIMPLE.contains(name) || SINGLE_PARAM.contains(name) ? Action.GATE : Action.OTHER;
        }
    }

    private Value register(Type type, Value size, Node site) {
        return register(type,size,site,null);
    }

    private Value register(Type type, Value size, Node site, Value label) {
        Integer count = size!=null && size.type==INTEGER && size.number.getAsInt()>=0 ? size.number.getAsInt() : null;
        Value reg = new Value(type,count==null ? PARTIAL : RESOLVED,"r"+out.registers.size(),site,count,List.of(),label);
        out.registers.add(reg);
        return reg;
    }

    private Value circuit(Node site, List<Value> regs, State state) {
        Value circuit = new Value(CIRCUIT,state,"c"+out.circuits.size(),site,null,regs);
        out.circuits.add(circuit);
        return circuit;
    }

    private Value construct(Invocation call) {
        Node n = call.site;
        List<Value> args = call.positional;
        Value first = args.isEmpty() ? call.keywords.get("size") : args.get(0);
        String name = call.name.substring(call.name.lastIndexOf('.')+1);
        switch (name) {
            case "QuantumRegister": return register(QUANTUM,first,n,args.size()>1 ? args.get(1) : call.keywords.get("name"));
            case "AncillaRegister": return register(ANCILLA,first,n);
            case "ClassicalRegister": return register(CLASSICAL,first,n);
            case "XGate": return new Value(INSTRUCTION,RESOLVED,name,n,null,args);
            case "Parameter": case "ParameterVector":
                return new Value(SYMBOL,RESOLVED,name,n,null,args);
            default:
                List<Value> regs = new ArrayList<>();
                State state = RESOLVED;
                for (int i=0;i<args.size();i++) {
                    Value arg = args.get(i);
                    if (arg.register()) regs.add(arg);
                    else if (arg.type==INTEGER && i<2) regs.add(register(i==0 ? QUANTUM : CLASSICAL,arg,n));
                    else state = PARTIAL;
                }
                if (call.keywords.containsKey("num_qubits")) regs.add(register(QUANTUM,call.keywords.get("num_qubits"),n));
                if (call.keywords.containsKey("num_clbits")) regs.add(register(CLASSICAL,call.keywords.get("num_clbits"),n));
                return circuit(n,regs,state==PARTIAL ? PARTIAL : SemanticAnalyzer.status(regs));
        }
    }

    Value bit(Value reg, int index, Node site) {
        return new Value(reg.type==CLASSICAL ? BIT : QUBIT,RESOLVED,reg.name+"["+index+"]",site,index,List.of(reg));
    }

    private Value operand(Value circuit, Value arg, boolean classical, Node site) {
        if (arg.type==SEQUENCE) {
            List<Value> bits = new ArrayList<>();
            for (Value v:arg.members) {
                if (v.type==SEQUENCE) return unknown(site);
                bits.add(operand(circuit,v,classical,site));
            }
            return new Value(SEQUENCE,SemanticAnalyzer.status(bits),arg.name,site,bits.size(),bits);
        }
        if (arg.type==INTEGER && circuit!=null && circuit.state==RESOLVED) {
            int index = arg.number.getAsInt();
            for (Value reg:circuit.members) {
                if ((reg.type==CLASSICAL)!=classical) continue;
                if (index<0) return unknown(site);
                if (index<reg.number.getAsInt()) return bit(reg,index,site);
                index -= reg.number.getAsInt();
            }
            return unknown(site);
        }
        if (arg.register() || arg.type==BIT || arg.type==QUBIT) {
            Value reg = arg.register() ? arg : arg.members.get(0);
            if (circuit!=null && circuit.members.contains(reg) && (reg.type==CLASSICAL)==classical) return arg;
        }
        return unknown(site);
    }

    private Value unknown(Node site) {
        out.diagnostics.add(new Issue(PARTIAL,site.span,"Unresolved operand"));
        return new Value(UNKNOWN,PARTIAL,"operand",site,null,List.of());
    }

    Value apply(Invocation call) {
        if (call.action==Action.CONSTRUCT) return construct(call);
        out.operations.add(call);
        Node n = call.site;
        Value receiver = call.receiver.orElse(null);
        List<Value> args = call.positional;
        switch (call.action) {
            case CONFIGURE:
                return new Value(BACKEND,RESOLVED,call.name,n,null,args);
            case EXECUTE:
                return new Value(UNKNOWN,PARTIAL,"execution",n,null,args);
            case TRANSPILE: case TRANSFORM:
                Value source = call.action==Action.TRANSFORM ? receiver :
                    args.isEmpty()?call.keywords.get("circuits"):args.get(0);
                if (source==null || source.type!=CIRCUIT) return unknown(n);
                if (call.name.equals("copy") && args.isEmpty() && call.keywords.isEmpty())
                    return circuit(n,source.members,source.state);
                if (call.name.equals("assign_parameters")) {
                    Value inplace=call.keywords.get("inplace");
                    if (inplace!=null && inplace.type==INTEGER && inplace.number.getAsInt()==1)
                        return new Value(LITERAL,RESOLVED,"None",n,null,List.of());
                    return circuit(n,source.members,source.state);
                }
                return circuit(n,source.members,PARTIAL);
            case ENCAPSULATE: case CONDITION:
                return new Value(INSTRUCTION,receiver.state,call.name,n,null,List.of(receiver));
            default: break;
        }
        int params = SINGLE_PARAM.contains(call.name) || call.action==Action.INITIALIZE
                || call.action==Action.APPEND || call.action==Action.COMPOSE ? 1 :
            call.name.equals("r") ? 2 : call.name.equals("cu") ? 4 :
            Set.of("u","cu3").contains(call.name) ? 3 : 0;
        for (int i=0;i<args.size();i++) {
            Value v = args.get(i);
            if (i<params) call.parameters.add(v);
            else call.operands.add(operand(receiver,v,isClassical(call,i),n.child(i+1)));
        }
        // Method argument order, not keyword spelling order, identifies control and target.
        List<String> order=List.of("control_qubit","target_qubit","qubit1","qubit2","qubit","qubits",
            "qargs","clbit","cbit","clbits","cargs","theta","phi","lam","gamma");
        List<String> keys=new ArrayList<>(call.keywords.keySet());
        keys.sort(java.util.Comparator.comparingInt(order::indexOf));
        for (String key:keys) {
            Value v=call.keywords.get(key);
            if (OPERANDS.contains(key))
                call.operands.add(operand(receiver,v,Set.of("clbit","cbit","clbits","cargs").contains(key),v.origin));
            else if (!key.equals("label")) call.parameters.add(v);
        }
        if (call.action==Action.COMPOSE) {
            Value inplace = call.keywords.get("inplace");
            if (inplace==null || (inplace.type==INTEGER && inplace.number.getAsInt()==0))
                return circuit(n,receiver.members,receiver.state);
            return new Value(UNKNOWN,PARTIAL,"inplace",n,null,List.of(receiver));
        }
        return new Value(INSTRUCTION,SemanticAnalyzer.status(call.operands),call.name,n,null,List.of(receiver));
    }

    private static boolean isClassical(Invocation call, int index) {
        return (call.action==Action.MEASURE && index==1)
            || ((call.action==Action.APPEND || call.action==Action.COMPOSE) && index==2);
    }
}
