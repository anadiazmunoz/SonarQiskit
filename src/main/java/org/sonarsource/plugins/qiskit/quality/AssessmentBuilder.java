package org.sonarsource.plugins.qiskit.quality;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.Node;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.Program;
/** Single assessment, independent of scanner settings and rule activation. */
final class AssessmentBuilder {
    final Program program;
    final Map<Node,String> owners = new IdentityHashMap<>();
    final Map<Node,Node> parents = new IdentityHashMap<>();
    final Set<String> blocked = new LinkedHashSet<>();
    private final Map<String,RuleEngine.Observation> rules = new LinkedHashMap<>();
    static final String[] IRQ={"IRQ_ANALIZ","IRQ_MODUL","IRQ_MODIF","IRQ_REUT","IRQ_PROB"};
    private final Map<String,List<String>> locations=new LinkedHashMap<>();
    private final List<String[]> rows=new ArrayList<>();

    void blockAll() {
        Collections.addAll(blocked,IRQ);
        Collections.addAll(blocked,"AQ","CW","CD","CCG","QO","QCC","QD","RP","QUS","QUC","QRA");
    }

    void row(String route,String key,String scope,String state,Object numerator,Object denominator,String span,String evidence) {
        rows.add(new String[]{route,key,scope,state,numerator.toString(),denominator.toString(),span,evidence});
    }

    void raw(String route,String key,String scope,Node n,long value) {
        row(route,key,scope,"RESOLVED",value,"",site(n),"");
    }

    void raw(String route,String key,String scope,Node n,long num,long den) {
        row(route,key,scope,den==0?"ZERO_DENOMINATOR":"RESOLVED",num,den,site(n),"");
    }

    void diagnostic(String code,String reason,Node n) {
        row("diagnostic",code,"selection","UNRESOLVED","","",site(n),reason);
    }

    static String span(SourceDocument.Span s) { return s.sourceId+"@"+s.start+":"+s.end; }
    AssessmentBuilder(Program p) {
        program = p;
        for (var module:p.modules.values()) module.syntax.root.ifPresent(n -> index(n,module.name));
        for (var d:p.diagnostics)
            row("diagnostic",d.state.name(),"selection","UNRESOLVED","","",span(d.span),d.reason);
    }

    private void index(Node n,String owner) {
        owners.put(n,owner);
        for (Node c:n.children) {
            parents.put(c,n);
            boolean body = (n.kind==org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind.FUNCTION
                || n.kind==org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind.CLASS) && c==n.last();
            index(c,body ? site(n) : owner);
        }
    }

    static String site(Node n) {
        return n.span.sourceId+"@"+n.span.start+":"+n.span.end;
    }
    void rule(RuleEngine.Observation o,Node n,Node... related) {
        String id = o.rule.name()+":"+o.id;
        RuleEngine.Observation previous = rules.putIfAbsent(id,o);
        if (previous!=null && (previous.state!=o.state || o.rule==RuleEngine.Rule.QCR08 && !previous.evidence.equals(o.evidence)))
            rules.put(id,new RuleEngine.Observation(o.rule,o.id,o.unit,RuleEngine.State.UNRESOLVED,"Conflicting observations"));
        var spans = locations.computeIfAbsent(id,k->new ArrayList<>());
        spans.add(span(n.span));
        for (Node r:related) spans.add(span(r.span));
    }

    String digest() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (var m:program.modules.values()) {
                for (String part:List.of(m.name,m.source.id,m.source.text)) {
                    byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                    digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                    digest.update(bytes);
                }
            }
            StringBuilder hex = new StringBuilder();
            for (byte b:digest.digest()) hex.append(String.format(Locale.ROOT,"%02x",b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static String escape(String text) {
        return text.replace("\\","\\\\").replace("\t","\\t").replace("\r","\\r").replace("\n","\\n");
    }

    String finish(String config) {
        Map<String,Map<String,long[]>> groups=new TreeMap<>();
        rules.forEach((id,o)->{
            int g=o.rule.group;
            String route=g>=0?IRQ[g]:o.rule==RuleEngine.Rule.QCR09?"QD":"RP";
            row(route,o.rule.name(),o.unit,o.state.name(),"","",String.join(";",locations.get(id)),id+" "+o.evidence);
            if (o.state==RuleEngine.State.UNRESOLVED) blocked.add(route);
            if (g<0) return;
            long[] c=groups.computeIfAbsent(route,k->new TreeMap<>()).computeIfAbsent(o.unit,k->new long[2]);
            if (o.state==RuleEngine.State.VIOLATION) c[0]++;
            if (o.state==RuleEngine.State.VIOLATION || o.state==RuleEngine.State.COMPLIANT) c[1]++;
        });
        for (RuleEngine.Rule rule:RuleEngine.Rule.values()) {
            String route=rule.group>=0?IRQ[rule.group]:rule==RuleEngine.Rule.QCR09?"QD":"RP";
            long known=0,violations=0,unknown=0,excluded=0;
            for (var o:rules.values()) if (o.rule==rule) {
                switch(o.state) {
                    case NOT_APPLICABLE: excluded++; break;
                    case UNRESOLVED: unknown++; break;
                    case VIOLATION: violations++; known++; break;
                    default: known++;
                }
            }
            String state=blocked.contains(route)?(known>0?"PARTIAL":"UNRESOLVED"):
                known==0?"EMPTY_POPULATION":"OBSERVED";
            row("inventory","population_"+rule.name(),"selection",state,"","","",
                "observed="+known+" violations="+violations+" unresolved="+unknown+" excluded="+excluded);
        }
        for (String route:IRQ) {
            if (!blocked.contains(route) && (!groups.containsKey(route) ||
                groups.get(route).values().stream().allMatch(c->c[1]==0)))
                row(route,"coverage","selection","EMPTY_POPULATION","","","","");
        }
        groups.forEach((route,units)->units.forEach((unit,c)->{
            if (blocked.contains(route) || c[1]==0) return;
            row(route,"NIRQ",unit,"RESOLVED",c[0],"","","");
            row(route,"NAPP",unit,"RESOLVED",c[1],"","","");
            row(route,"IRQ",unit,c[1]==0?"ZERO_DENOMINATOR":"RESOLVED",c[0],c[1],"","");
        }));
        for (String p:List.of("CD","QO","QD","CCG","QCC","CW","AQ","RP","QRA","QUS","QUC")) {
            String key=Map.of("CD","NPUE","QO","NREC","QD","OPT_Q","CCG","NPUE","QCC","N","CW","CW","AQ","declared",
                "RP","NCPA","QRA","member","QUS","O").getOrDefault(p,"NUFQ");
            if (!blocked.contains(p) && rows.stream().noneMatch(r->r[1].equals(key) && r[3].equals("RESOLVED") && !r[4].equals("0")))
                row(p,"coverage","selection","EMPTY_POPULATION","","","","");
        }
        row("metadata","offsets","selection","CONTEXT","","","","Unicode code points; zero-based start, exclusive end");
        row("metadata","QCR07_scope","selection","CONTEXT","","","","Mutations with traced transpilation only");
        row("metadata","analyzer","selection","CONTEXT","","","","2.0.0-measurement-SNAPSHOT; TSV v2; RP independent slots v1");
        row("metadata","representation","selection","CONTEXT","","","","Python source + static occurrence trace");
        row("metadata","api","selection","CONTEXT","","","",ModelConfig.API);
        for (String p:new TreeSet<>(blocked)) row(p,"coverage","selection","UNRESOLVED","","","","Incomplete evidence");
        for (String[] row:rows) {
            if (blocked.contains(row[0]) && (row[3].equals("RESOLVED") || row[3].equals("ZERO_DENOMINATOR"))) row[3]="PARTIAL";
        }
        String prefix=digest()+"\t"+ModelConfig.VERSION+"\t"+escape(config);
        StringBuilder out=new StringBuilder("digest\tmodel\tcontext\troute\tkey\tunit\tstate\tnumerator\tdenominator\tspans\tevidence\tcoverage\n");
        for (String[] r:rows) {
            out.append(prefix);
            for (String field:r) out.append('\t').append(escape(field));
            out.append(blocked.contains(r[0])?"\tINCOMPLETE\n":"\tOBSERVED\n");
        }
        return out.toString();
    }
}
