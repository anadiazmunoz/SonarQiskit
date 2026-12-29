package org.sonarsource.plugins.qiskit.quality;

import java.util.*;
import org.sonar.api.batch.fs.InputFile;
import org.sonar.api.batch.sensor.SensorContext;
import org.sonar.api.measures.Metric;
import org.sonar.api.measures.Metrics;
import org.sonar.api.server.rule.RulesDefinition;
import org.sonar.api.rule.RuleKey;

/** Only unambiguous raw observations are projected. The TSV retains every scope. */
public final class ScannerProjection {
    static final String REPOSITORY="qiskitmeasurement";
    static final Map<String,Metric<Integer>> METRICS=metrics();

    private static Map<String,Metric<Integer>> metrics() {
        Map<String,Metric<Integer>> map=new LinkedHashMap<>();
        for (String name:List.of("CW","CD","parallel_layers","NPUE","NP_CP1","NP_CP2","NP_CP3",
                "N","E","P","C","IGDQ","NREC","NQ_MFIN","NMI","NODM","NAnc","N_Anc_named",
                "N_Anc_typed","NUFQ","NOPSLOCAL","O","D","NPE","NPI","NCPA","NCPR","NCPD",
                "NPC_Q","NPD_Q","OPD_Q","OPT_Q","quantum_source_statements")) add(map,name);
        for (String family:AssessmentBuilder.IRQ) {
            add(map,family+"_NAPP");
            add(map,family+"_NIRQ");
        }
        return Collections.unmodifiableMap(map);
    }

    private static void add(Map<String,Metric<Integer>> map,String name) {
        map.put(name,new Metric.Builder("sqkm_"+name.toLowerCase(Locale.ROOT),"Qiskit "+name,Metric.ValueType.INT)
            .setDomain("SonarQiskit").setQualitative(false).create());
    }

    public static final class Counts implements Metrics {
        public List<Metric> getMetrics() { return new ArrayList<Metric>(METRICS.values()); }
    }

    public static final class Rules implements RulesDefinition {
        public void define(Context context) {
            var repository=context.createRepository(REPOSITORY,"py").setName("SonarQiskit");
            String[] labels={"Repeated measurement of unchanged state","Unnecessary classical register",
                "Unused declared qubit","Circuit incorporation requiring integration","Discarded composition",
                "Import outside public API","Gate added after optimized transpilation","Removed or deprecated API",
                "Duplicated operation window","Parameter variation observation","Missing subcircuit encapsulation",
                "Required seed absent","Uncontrolled stochastic extension"};
            for (RuleEngine.Rule rule:RuleEngine.Rule.values()) {
                String label=labels[rule.ordinal()];
                repository.createRule(rule.name()).setName(label).setHtmlDescription("<p>"+label+
                    ". Activation affects issue reporting only. Consult the local TSV for applicability and evidence.</p>");
            }
            repository.done();
        }
    }

    static Map<String,Integer> scalars(String report) {
        Map<String,Integer> values=new LinkedHashMap<>();
        Set<String> multiple=new HashSet<>();
        report.lines().skip(1).forEach(line->{
            String[] r=line.split("\t",-1);
            if (!r[6].equals("RESOLVED") || !r[8].isEmpty() || !r[11].equals("OBSERVED")) return;
            String key=r[4].equals("NIRQ") || r[4].equals("NAPP") ? r[3]+"_"+r[4] : r[4];
            if (METRICS.containsKey(key) && values.putIfAbsent(key,Integer.valueOf(r[7]))!=null) multiple.add(key);
        });
        values.keySet().removeAll(multiple);
        return values;
    }

    static void publish(SensorContext context,InputFile file,String source,String report) {
        scalars(report).forEach((key,value)->context.<Integer>newMeasure()
            .forMetric(METRICS.get(key)).on(file).withValue(value).save());
        int[] lines=new int[source.codePointCount(0,source.length())+1];
        int number=1;
        for (int i=0,k=0;i<source.length();k++) {
            lines[k]=number;
            int c=source.codePointAt(i);
            if (c=='\n') number++;
            i+=Character.charCount(c);
        }
        report.lines().skip(1).forEach(line->{
            String[] r=line.split("\t",-1);
            if (!r[6].equals("VIOLATION") || !r[4].startsWith("QCR")) return;
            RuleKey rule=RuleKey.of(REPOSITORY,r[4]);
            if (context.activeRules().find(rule)==null) return;
            var span=java.util.regex.Pattern.compile("@([0-9]+):[0-9]+(?:;|$)").matcher(r[9]);
            if (!span.find()) return;
            int offset=Integer.parseInt(span.group(1));
            if (offset>=lines.length || lines[offset]<1 || lines[offset]>file.lines()) return;
            var issue=context.newIssue().forRule(rule);
            issue.at(issue.newLocation().on(file).at(file.selectLine(lines[offset]))
                .message(r[4]+" — "+r[10].substring(0,Math.min(500,r[10].length())))).save();
        });
    }

    private ScannerProjection() {}
}
