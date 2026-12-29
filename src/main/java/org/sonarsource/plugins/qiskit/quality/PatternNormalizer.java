package org.sonarsource.plugins.qiskit.quality;
import java.util.*;
import java.math.BigDecimal;
/** Canonical keys over resolved operations. Only explicitly marked numeric parameters vary. */
public final class PatternNormalizer {
    private static List<Integer> relative(List<String> values,Map<String,Integer> map) {
        List<Integer> r=new ArrayList<>();
        for(String v:values)r.add(map.computeIfAbsent(v,k->map.size()));
        return r;
    }
    public static String canonical(String p) {
        if(!p.startsWith("num:"))return p;
        return "num:"+new BigDecimal(p.substring(4)).stripTrailingZeros().toPlainString();
    }
    public static List<Object> key(List<DuplicationMetrics.Op> ops,boolean variable) {
        return key(ops,variable,true);
    }
    // RP compares independent numeric slots. Only QD requires equal-value ties in the shape.
    static List<Object> reuseShape(List<DuplicationMetrics.Op> ops) {
        return key(ops,true,false);
    }
    private static List<Object> key(List<DuplicationMetrics.Op> ops,boolean variable,boolean ties) {
        Map<String,Integer> q=new HashMap<>(),c=new HashMap<>(),p=new HashMap<>();
        List<Object> out=new ArrayList<>();
        for(DuplicationMetrics.Op o:ops) {
            List<Object> ps=new ArrayList<>();
            for(String raw:o.params) {
                String v=canonical(raw);
                ps.add(variable&&(v.startsWith("num:") || v.startsWith("pi:"))?List.of("numeric",ties?p.computeIfAbsent(v,k->p.size()):0):List.of("exact",v));
            }
            out.add(List.of(o.type,o.condition,relative(o.q,q),relative(o.c,c),ps));
        }
        return out;
    }
}
