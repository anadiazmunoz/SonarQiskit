package org.sonarsource.plugins.qiskit.quality;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.sonarsource.plugins.qiskit.semantic.Program;
import org.sonarsource.plugins.qiskit.quality.QualityAnalyzer.*;

/** Explicit analyst input. A review names sites from the same unreviewed selection. */
final class MeasurementInputs {
    private MeasurementInputs() {}

    static Context context(Map<String,ModifiabilityRules.ApiEvidence> catalog,String seeds) {
        Set<ReuseTestabilityRules.Seed> required=EnumSet.noneOf(ReuseTestabilityRules.Seed.class);
        if (!seeds.isEmpty()) for (String item:seeds.split(",",-1))
            if (!required.add(ReuseTestabilityRules.Seed.valueOf(item)))
                throw new IllegalArgumentException("Duplicate seed requirement");
        boolean defaults=catalog.isEmpty();
        String revision=defaults ? (required.isEmpty()?"sdk-"+ModelConfig.API:"reproduction") : "external";
        return new Context(revision,!required.isEmpty(),required,false,defaults?ApiCatalog.sdk():catalog);
    }

    static String measure(Program program,Context context,Path review) throws IOException {
        var analyzer=new QualityAnalyzer();
        String first=analyzer.evaluate(program,context);
        if (review==null) return first;
        if (!Files.isRegularFile(review) || Files.size(review)>1_000_000)
            throw new IOException("Invalid review size or type");
        Set<String> sites=new HashSet<>();
        first.lines().skip(1).map(l->l.split("\t",-1))
            .filter(r->Set.of("QCR04","QCR11","QCR13").contains(r[4]) && "UNRESOLVED".equals(r[6]))
            .forEach(r->sites.add(r[10].split(" ",2)[0]));
        Map<String,Map<Fact,Boolean>> facts=new TreeMap<>();
        List<String> rows=Files.readAllLines(review);
        if (rows.size()<2) throw new IOException("Empty review");
        String[] header=rows.get(0).split("\t",-1);
        if (header.length!=3 || !header[0].equals("review-v1") || !header[1].matches("[a-f0-9]{64}"))
            throw new IOException("Invalid review header");
        for (String line:rows.subList(1,rows.size())) {
            String[] r=line.split("\t",-1);
            if (r.length!=3 || !sites.contains(r[0]) || !Set.of("true","false").contains(r[2]))
                throw new IOException("Invalid review site or value");
            Fact fact=Fact.valueOf(r[1]);
            if (facts.computeIfAbsent(r[0],k->new EnumMap<>(Fact.class))
                    .putIfAbsent(fact,Boolean.valueOf(r[2]))!=null)
                throw new IOException("Duplicate review fact");
        }
        return analyzer.evaluate(program,context,new Review(header[1],header[2],facts));
    }
}
