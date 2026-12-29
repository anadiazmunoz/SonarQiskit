package org.sonarsource.plugins.qiskit.semantic;

import java.util.*;
import org.sonarsource.plugins.qiskit.parsing.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Node;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind;
import org.sonarsource.plugins.qiskit.semantic.Program.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.State.*;
import static org.sonarsource.plugins.qiskit.semantic.Program.Type.*;

/** No module loading or reflection. Only explicitly supplied documents participate. */
public final class SemanticAnalyzer {
    public Program analyze(SourceDocument source) {
        return analyze(Map.of(source.id, source));
    }

    public Program analyze(Map<String,SourceDocument> documents) {
        return new Session().run(documents);
    }

    private static final class Scope {
        final String id;
        final Scope parent;
        final Map<String,Value> names = new LinkedHashMap<>();
        Scope(String id, Scope parent) { this.id = id; this.parent = parent; }

        Value lookup(String name) {
            for (Scope s=this; s!=null; s=s.parent) {
                if (s.names.containsKey(name)) return s.names.get(name);
            }
            return null;
        }
    }

    private static final class Limit extends RuntimeException {
        final Node node;
        Limit(Node node) { this.node = node; }
    }

    private static final class Session {
        final Builder out = new Builder();
        final Map<String,Scope> modules = new HashMap<>();
        final Set<String> ready = new HashSet<>(), loading = new HashSet<>();
        final Map<Value,Scope> closures = new IdentityHashMap<>();
        final Map<Value,Map<String,Value>> defaults = new IdentityHashMap<>();
        final Deque<Node> path = new ArrayDeque<>();
        final Set<Node> active = new HashSet<>();
        final QuantumModel quantum = new QuantumModel(out);
        int steps;
        Invocation guard;
        boolean alternative;
        final Map<Node,Invocation> alternatives = new IdentityHashMap<>();

        Program run(Map<String,SourceDocument> docs) {
            if (docs.size()>64) return oversized(docs.values().iterator().next());
            long chars = 0;
            for (var entry : new TreeMap<>(docs).entrySet()) {
                var doc = entry.getValue();
                if ((chars += doc.text.length()) > 2_000_000) return oversized(doc);
                var parsed = new PythonParser().parse(doc);
                Scope scope = new Scope(entry.getKey(), null);
                modules.put(scope.id, scope);
                out.modules.put(scope.id, new Program.Module(scope.id, doc, parsed, scope.names));
                for (var d : parsed.diagnostics) out.diagnostics.add(new Issue(
                    d.problem==ParseResult.Problem.LIMIT ? UNSUPPORTED : ERROR,d.span,d.message));
            }
            try {
                for (var m : out.modules.values()) m.syntax.root.ifPresent(root -> index(root,null));
                for (String name : out.modules.keySet()) load(name);
            } catch (StackOverflowError overflow) {
                out.diagnostics.add(new Issue(UNSUPPORTED,docs.values().iterator().next().origin(),"Stack budget"));
            } catch (Limit stop) {
                out.diagnostics.add(new Issue(UNSUPPORTED,stop.node.span,"Expansion budget exceeded"));
            }
            return new Program(out);
        }

        Program oversized(SourceDocument doc) {
            out.diagnostics.add(new Issue(UNSUPPORTED,doc.origin(),"Module or project size limit"));
            return new Program(out);
        }

        void tick(Node n) {
            if (++steps>100_000 || out.calls.size()>=10_000 || out.bindings.size()>=20_000)
                throw new Limit(n);
        }

        void index(Node n, Node owner) {
            for (Node child:n.children) if (child.kind==Kind.WITH) controlParents.put(child,n);
            if (n.kind==Kind.MODULE || n.kind==Kind.CLASS || n.kind==Kind.FUNCTION) {
                out.sites.put(n,new ArrayList<>());
                out.parents.put(n,owner);
                if (n.kind!=Kind.MODULE) out.definitions.add(n);
                for (Node c:n.children) index(c,n.kind==Kind.MODULE || c==n.last() ? n : owner);
                return;
            }

            if (Set.of(Kind.IF,Kind.FOR,Kind.WHILE,Kind.WITH).contains(n.kind)) out.controls.add(n);
            for (Node c : n.children) index(c,owner);
            if (n.kind==Kind.CALL) {
                out.originalCalls.add(n);
                out.sites.get(owner).add(n);
            }
        }

        void load(String name) {
            if (ready.contains(name) || !loading.add(name)) return;
            out.modules.get(name).syntax.root.ifPresent(root -> statement(root,modules.get(name)));
            loading.remove(name);
            ready.add(name);
        }

        Value problem(Node n, State state, String why) {
            out.diagnostics.add(new Issue(state,n.span,why));
            return new Value(Type.UNKNOWN,state,why,n,null,List.of());
        }

        void bind(Scope s, String name, Value v, Node site) {
            tick(site);
            s.names.put(name,v);
            out.bindings.add(new Binding(s.id,name,site,v));
        }

        Value imported(Node n) {
            String full = n.child(0).value;
            int dot = full.lastIndexOf('.');
            String mod = modules.containsKey(full) ? full : dot<0 ? full : full.substring(0,dot);
            if (modules.containsKey(mod)) {
                if (loading.contains(mod)) return problem(n,PARTIAL,"Cyclic import "+mod);
                load(mod);
                if (full.equals(mod)) return value(MODULE,mod,n);
                Value v = modules.get(mod).names.get(full.substring(dot+1));
                return v == null ? problem(n,State.UNKNOWN,full) : v;
            }
            return new Value(IMPORT,QuantumModel.knownModule(full) ? RESOLVED : PARTIAL,full,n,null,List.of());
        }

        // A non-null result represents a return from the current block.
        Value statement(Node n, Scope s) {
            tick(n);
            switch (n.kind) {
                case MODULE: case BLOCK: case STATEMENT:
                    for (Node child : n.children) {
                        Value returned = statement(child,s);
                        if (returned!=null) return returned;
                    }
                    break;
                case IMPORT:
                    for (Node item : n.children) bind(s,item.value,imported(item),item);
                    break;
                case ASSIGN:
                    Value rhs = n.last().kind==Kind.ANNOTATION ? problem(n,State.UNKNOWN,"Annotation only")
                        : eval(n.last(),s);
                    if (!Set.of("=",":").contains(n.value)) rhs = problem(n,UNSUPPORTED,"Augmented assignment");
                    for (int i=0;i<n.children.size()-1;i++) {
                        Node target = n.child(i);
                        if (target.kind==Kind.NAME) bind(s,target.value,rhs,target);
                        else if (target.kind!=Kind.ANNOTATION) {
                            Value invalid = problem(target,UNSUPPORTED,"Assignment target");
                            if (target.kind==Kind.TUPLE || target.kind==Kind.LIST) {
                                for (Node part : target.children)
                                    if (part.kind==Kind.NAME) bind(s,part.value,invalid,part);
                            }
                        }
                    }
                    break;
                case FUNCTION:
                    Value fn = value(FUNCTION,s.id+"."+n.value,n);
                    Map<String,Value> values = new HashMap<>();
                    for (Node p : n.child(1).children) {
                        if (!p.children.isEmpty() && p.last().kind!=Kind.ANNOTATION)
                            values.put(p.value,eval(p.last(),s));
                    }
                    defaults.put(fn,values);
                    closures.put(fn,s);
                    bind(s,n.value,fn,n);
                    break;
                case CLASS:
                    Value cls = value(CLASS,s.id+"."+n.value,n);
                    Scope body = new Scope(cls.name,s);
                    closures.put(cls,body);
                    statement(n.last(),body);
                    bind(s,n.value,cls,n);
                    break;
                case RETURN: return n.children.isEmpty() ? value(LITERAL,"None",n) : eval(n.last(),s);
                case IF:
                    for (int i=0;i<n.children.size();i+=2) {
                        if (i==n.children.size()-1) return statement(n.child(i),s);
                        Value cond = eval(n.child(i),s);
                        if (cond.type!=INTEGER) return uncertain(n,s);
                        if (cond.number.getAsInt()!=0) return statement(n.child(i+1),s);
                    }
                    break;
                case FOR:
                    Value iterable = eval(n.child(1),s);
                    if (n.child(0).kind!=Kind.NAME || (iterable.type!=SEQUENCE && iterable.type!=RANGE))
                        return uncertain(n,s);
                    if (iterable.members.size()>256) throw new Limit(n);
                    for (Value v : iterable.members) {
                        bind(s,n.child(0).value,v,n.child(0));
                        Value r = statement(n.child(2),s);
                        if (r!=null) return r;
                    }
                    if (n.children.size()>3) return statement(n.last(),s);
                    break;
                case WHILE:
                    for (int i=0;;i++) {
                        Value test = eval(n.child(0),s);
                        if (test.type!=INTEGER) return uncertain(n,s);
                        if (test.number.getAsInt()==0) return n.children.size()>2 ? statement(n.last(),s) : null;
                        if (i>=256) throw new Limit(n);
                        Value r = statement(n.child(1),s);
                        if (r!=null) return r;
                    }
                case WITH: return controlled(n,s);
                case UNSUPPORTED:
                    if (Set.of("break_stmt","continue_stmt").contains(n.value))
                        throw new Limit(n);
                    invalidate(n,s,problem(n,UNSUPPORTED,n.value));
                    break;
                default: eval(n,s);
            }
            return null;
        }

        // Preserve an alternative as a guarded region, never as an unconditional sequence.
        // Assignments, nested decisions and general Python context managers remain unknown.
        Value controlled(Node n,Scope s) {
            Node context=n.child(0);
            if (n.children.size()!=2 || guard!=null) return uncertain(n,s);
            Invocation control=alternatives.remove(n);
            boolean other=control!=null;
            if (!other) {
                eval(context.child(0),s);
                if (out.operations.isEmpty()) return uncertain(n,s);
                control=out.operations.get(out.operations.size()-1);
                if (control.site!=context.child(0) || control.action!=Action.CONDITION ||
                    !Set.of("if_test","while_loop").contains(control.name) || control.positional.size()!=1)
                    return uncertain(n,s);
                Value condition=control.positional.get(0);
                if (condition.type!=SEQUENCE || condition.members.size()!=2 ||
                    !Set.of(BIT,CLASSICAL).contains(condition.members.get(0).type) ||
                    condition.members.get(1).type!=INTEGER) return uncertain(n,s);
                if (context.children.size()>1) {
                    if (!control.name.equals("if_test") || context.last().kind!=Kind.NAME) return uncertain(n,s);
                    Node parent=findParentBlock(n);
                    if (parent==null) return uncertain(n,s);
                    int next=parent.children.indexOf(n)+1;
                    if (next>=parent.children.size()) return uncertain(n,s);
                    Node sibling=parent.child(next);
                    if (sibling.kind!=Kind.WITH || sibling.child(0).child(0).kind!=Kind.NAME ||
                        !sibling.child(0).child(0).value.equals(context.last().value)) return uncertain(n,s);
                    alternatives.put(sibling,control);
                }
            }
            if (!simpleBody(n.last())) return uncertain(n,s);
            int start=out.operations.size();
            guard=control;
            alternative=other;
            try { statement(n.last(),s); }
            finally { guard=null; alternative=false; }
            if (start==out.operations.size()) return uncertain(n,s);
            for (Invocation op:out.operations.subList(start,out.operations.size()))
                if (!op.receiver.equals(control.receiver) || op.action==Action.CONDITION) return uncertain(n,s);
            return null;
        }

        final Map<Node,Node> controlParents=new IdentityHashMap<>();
        Node findParentBlock(Node n) { return controlParents.get(n); }

        boolean simpleBody(Node n) {
            if (n.kind==Kind.STATEMENT) return n.child(0).kind==Kind.CALL;
            return n.kind==Kind.BLOCK && n.children.stream().allMatch(this::simpleBody);
        }

        Value uncertain(Node n, Scope s) {
            Value ambiguous = problem(n,PARTIAL,"Uncertain control flow");
            return invalidate(n,s,ambiguous) ? ambiguous : null;
        }

        boolean invalidate(Node n, Scope s, Value ambiguous) {
            tick(n);
            if (n.kind==Kind.FUNCTION || n.kind==Kind.CLASS || n.kind==Kind.BIND_IMPORT) {
                bind(s,n.value,ambiguous,n);
                return false;
            }
            if (n.kind==Kind.ASSIGN || n.kind==Kind.FOR || n.kind==Kind.CONTEXT) {
                int start = n.kind==Kind.CONTEXT ? 1 : 0;
                int end = n.kind==Kind.ASSIGN ? n.children.size()-1 : Math.min(start+1,n.children.size());
                for (int i=start;i<end;i++) if (n.child(i).kind==Kind.NAME) bind(s,n.child(i).value,ambiguous,n);
            }
            boolean returns = n.kind==Kind.RETURN;
            for (Node child:n.children) returns |= invalidate(child,s,ambiguous);
            return returns;
        }

        Value eval(Node n, Scope s) {
            tick(n);
            switch (n.kind) {
                case NAME:
                    Value found = s.lookup(n.value);
                    if (found!=null) {
                        if (found.type==Type.UNKNOWN) out.diagnostics.add(new Issue(found.state,n.span,"Unresolved "+n.value));
                        return found;
                    }
                    if (n.value.equals("range")) return value(IMPORT,"builtins.range",n);
                    return problem(n,State.UNKNOWN,n.value);
                case LITERAL:
                    if (n.value.equals("True") || n.value.equals("False"))
                        return integer(n.value.equals("True") ? 1 : 0,n);
                    try { return integer(Integer.parseInt(n.value),n); }
                    catch (NumberFormatException ignored) { return value(LITERAL,n.value,n); }
                case EXPRESSION:
                    Value left = eval(n.child(0),s);
                    if (n.value.equals("and") || n.value.equals("or")) {
                        if (left.type!=INTEGER) return problem(n,PARTIAL,"Unknown short circuit");
                        boolean truth = left.number.getAsInt()!=0;
                        return truth==n.value.equals("or") ? left : eval(n.last(),s);
                    }
                    if (n.children.size()==1 && !Set.of("+","-","not").contains(n.value))
                        return problem(n,UNSUPPORTED,"Unary operator");
                    Value right = n.children.size()==1 ? null : eval(n.last(),s);
                    return expression(n,left,right);
                case MAPPING:
                    List<Value> pairs=new ArrayList<>();
                    for (Node entry:n.children) pairs.add(eval(entry,s));
                    return new Value(Type.MAPPING,status(pairs),"mapping",n,null,pairs);
                case LIST: case TUPLE:
                    List<Value> items = new ArrayList<>();
                    for (Node el:n.children) items.add(eval(el,s));
                    return new Value(SEQUENCE,status(items),n.kind.name(),n,items.size(),items);
                case INDEX:
                    Value base = eval(n.child(0),s);
                    Value index = eval(n.child(1),s);
                    if (!index.number.isPresent() || index.type!=INTEGER) return problem(n,PARTIAL,"Dynamic index");
                    int i = index.number.getAsInt();
                    if (base.number.isPresent()) {
                        int size = base.number.getAsInt();
                        if (i<0) i+=size;
                        if (i<0 || i>=size) return problem(n,ERROR,"Index outside bounds");
                        if (base.type==SEQUENCE || base.type==RANGE) return base.members.get(i);
                        if (base.register()) return quantum.bit(base,i,n);
                    }
                    return problem(n,PARTIAL,"Unknown indexed value");
                case ATTRIBUTE: return attribute(eval(n.child(0),s),n);
                case CALL: return call(n,s);
                default: return problem(n,UNSUPPORTED,n.value);
            }
        }

        Value attribute(Value receiver, Node n) {
            if (receiver.type==CIRCUIT && (n.value.equals("clbits") || n.value.equals("qubits"))) {
                List<Value> bits=new ArrayList<>();
                for (Value reg:receiver.members) if ((reg.type==CLASSICAL)==n.value.equals("clbits")) {
                    if (reg.number.isEmpty()) return problem(n,PARTIAL,"Unknown register size");
                    for (int i=0;i<reg.number.getAsInt();i++) {
                        tick(n);
                        bits.add(quantum.bit(reg,i,n));
                    }
                }
                return new Value(SEQUENCE,receiver.state,n.value,n,bits.size(),bits);
            }
            if (receiver.type==CIRCUIT && (n.value.equals("cregs") || n.value.equals("qregs"))) {
                List<Value> registers = new ArrayList<>();
                for (Value register : receiver.members)
                    if ((register.type==CLASSICAL)==n.value.equals("cregs")) registers.add(register);
                return new Value(SEQUENCE,receiver.state,n.value,n,registers.size(),registers);
            }
            if (receiver.type==CIRCUIT && quantum.action(receiver,n.value)!=Action.OTHER)
                return new Value(BOUND_METHOD,receiver.state,n.value,n,null,List.of(receiver));
            if (receiver.type==MODULE || receiver.type==CLASS || receiver.type==INSTANCE) {
                Scope scope = receiver.type==MODULE ? modules.get(receiver.name) : closures.get(receiver);
                Value attr = scope.names.get(n.value);
                if (attr!=null) return attr;
            }
            if (receiver.type==IMPORT) {
                if (receiver.name.length()+n.value.length()>1024) throw new Limit(n);
                return new Value(IMPORT,receiver.state,receiver.name+"."+n.value,n,null,List.of());
            }
            return problem(n,State.UNKNOWN,"Unresolved attribute "+n.value);
        }

        Value expression(Node n, Value a, Value b) {
            if (a.type!=INTEGER || (b!=null && b.type!=INTEGER))
                return new Value(SYMBOL,PARTIAL,n.value,n,null,b==null ? List.of(a) : List.of(a,b));
            int x = a.number.getAsInt(), y = b==null ? 0 : b.number.getAsInt();
            try {
                switch (n.value) {
                    case "+": return integer(Math.addExact(x,y),n);
                    case "-": return integer(b==null ? Math.negateExact(x) : Math.subtractExact(x,y),n);
                    case "*": return integer(Math.multiplyExact(x,y),n);
                    case "//": return integer(Math.toIntExact(Math.floorDiv((long)x,y)),n);
                    case "%": return integer(Math.floorMod(x,y),n);
                    case "<": return integer(x<y?1:0,n);
                    case ">": return integer(x>y?1:0,n);
                    case "<=": return integer(x<=y?1:0,n);
                    case ">=": return integer(x>=y?1:0,n);
                    case "==": return integer(x==y?1:0,n);
                    case "!=": return integer(x!=y?1:0,n);
                    case "not": return integer(x==0?1:0,n);
                    default: return new Value(SYMBOL,PARTIAL,n.value,n,null,List.of(a,b));
                }
            } catch (ArithmeticException ex) { return problem(n,PARTIAL,"Integer arithmetic"); }
        }

        Value call(Node n, Scope s) {
            Node target = n.child(0);
            Value receiver = null, fn = null;
            if (target.kind==Kind.ATTRIBUTE) {
                receiver = eval(target.child(0),s);
                if (Set.of(MODULE,CLASS,INSTANCE,IMPORT).contains(receiver.type))
                    fn = attribute(receiver,target);
            } else fn = eval(target,s);
            String name = fn!=null && fn.type!=Type.UNKNOWN ? fn.name : target.value;
            if (fn!=null && fn.type==BOUND_METHOD) {
                receiver=fn.members.get(0);
                fn=null;
            }
            List<Value> args = new ArrayList<>();
            Map<String,Value> kw = new LinkedHashMap<>();
            boolean unsupported = false;
            for (int i=1;i<n.children.size();i++) {
                Node arg = n.child(i);
                if (arg.kind==Kind.ARGUMENT) args.add(eval(arg.last(),s));
                else if (arg.kind==Kind.KEYWORD_ARGUMENT) {
                    if (kw.put(arg.value,eval(arg.last(),s))!=null) unsupported=true;
                } else unsupported=true;
            }
            boolean local = fn!=null && (fn.type==FUNCTION || fn.type==CLASS);
            Action action = local || (fn!=null && fn.type!=IMPORT) ? Action.OTHER : quantum.action(receiver,name);
            Invocation edge = new Invocation(n,s.id,name,receiver,local?fn:null,args,kw,new ArrayList<>(path),action);
            edge.guard(guard,alternative);
            out.calls.add(edge);
            Value result;
            if (unsupported) result = problem(n,UNSUPPORTED,"Argument unpacking or repeated keyword");
            else if (local && fn.type==CLASS) {
                Value instance = value(INSTANCE,name,n);
                closures.put(instance,closures.get(fn));
                result = instance;
                if (closures.get(fn).names.containsKey("__init__"))
                    problem(n,UNSUPPORTED,"Instance fields are not inferred");
            } else if (local) {
                if (receiver!=null && receiver.type==INSTANCE) args.add(0,receiver);
                result = invoke(fn,n,args,kw);
            } else if (fn!=null && fn.type==IMPORT && name.equals("builtins.range") && kw.isEmpty()) result = range(n,args);
            else if (action!=Action.OTHER) result = quantum.apply(edge);
            else result = problem(n,receiver!=null && receiver.type==CIRCUIT ? UNSUPPORTED : State.UNKNOWN,
                    "Unresolved call "+name);
            State state = result.state;
            if (state==RESOLVED && (status(args)!=RESOLVED || status(kw.values())!=RESOLVED
                    || receiver!=null && receiver.state!=RESOLVED)) state=PARTIAL;
            edge.finish(result,state);
            return result;
        }

        Value invoke(Value fn, Node site, List<Value> args, Map<String,Value> keywords) {
            Node def = fn.origin;
            if (path.size()>=32) throw new Limit(site);
            if (!active.add(def)) return problem(site,UNSUPPORTED,"Recursive call "+fn.name);
            path.addLast(site);
            try {
                Scope frame = new Scope(fn.name+"#"+out.calls.size(),closures.get(fn));
                Map<String,Value> kw = new HashMap<>(keywords);
                int i = 0;
                for (Node p : def.child(1).children) {
                    if (p.kind!=Kind.PARAMETER) return problem(site,UNSUPPORTED,"Variadic parameters");
                    Value v = i<args.size() ? args.get(i++) : kw.remove(p.value);
                    if (v==null) v = defaults.get(fn).get(p.value);
                    if (v==null) return problem(site,ERROR,"Missing "+p.value);
                    bind(frame,p.value,v,p);
                }
                if (i<args.size() || !kw.isEmpty()) return problem(site,ERROR,"Invalid arguments");
                reserveLocals(def.last(),frame);
                int before = out.diagnostics.size();
                Value result = statement(def.last(),frame);
                if (result!=null) return result;
                return new Value(LITERAL,before==out.diagnostics.size()?RESOLVED:PARTIAL,"None",site,null,List.of());
            } finally {
                active.remove(def);
                path.removeLast();
            }
        }

        void reserveLocals(Node n, Scope scope) {
            tick(n);
            if (n.kind==Kind.FUNCTION || n.kind==Kind.CLASS || n.kind==Kind.BIND_IMPORT) {
                reserve(n,scope);
                return;
            }
            if (n.kind==Kind.ASSIGN || n.kind==Kind.FOR) {
                int end = n.kind==Kind.FOR ? 1 : n.children.size()-1;
                for (int i=0;i<end;i++) if (n.child(i).kind==Kind.NAME) reserve(n.child(i),scope);
            }
            for (Node child:n.children) reserveLocals(child,scope);
        }

        void reserve(Node n, Scope scope) {
            scope.names.putIfAbsent(n.value,new Value(Type.UNKNOWN,State.UNKNOWN,n.value,n,null,List.of()));
        }

        Value range(Node n, List<Value> args) {
            if (args.isEmpty() || args.size()>3 || args.stream().anyMatch(a->a.type!=INTEGER))
                return problem(n,PARTIAL,"Unknown range");
            int start = args.size()==1 ? 0 : args.get(0).number.getAsInt();
            int end = args.get(args.size()==1 ? 0 : 1).number.getAsInt();
            int step = args.size()==3 ? args.get(2).number.getAsInt() : 1;
            if (step==0) return problem(n,ERROR,"Zero step");
            List<Value> items = new ArrayList<>();
            for (long j=start; step>0 ? j<end : j>end; j+=step) {
                if (items.size()>=256) return problem(n,UNSUPPORTED,"Range budget exceeded");
                tick(n);
                items.add(integer((int)j,n));
            }
            return new Value(RANGE,RESOLVED,"range",n,items.size(),items);
        }
    }

    static State status(Collection<Value> values) {
        return values.stream().allMatch(v->v.state==RESOLVED) ? RESOLVED : PARTIAL;
    }

    static Value integer(int i, Node n) {
        return new Value(INTEGER,RESOLVED,Integer.toString(i),n,i,List.of());
    }

    static Value value(Type type, String name, Node n) {
        return new Value(type,RESOLVED,name,n,null,List.of());
    }
}
