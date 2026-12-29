package org.sonarsource.plugins.qiskit.quality;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.sonar.api.batch.sensor.measure.NewMeasure;
import org.sonar.api.server.rule.RulesDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sonar.api.batch.fs.*;
import org.sonar.api.batch.sensor.SensorContext;
import static org.junit.jupiter.api.Assertions.*;

class SensorTest {
    private static <T> T stub(Class<T> type,Map<String,Object> methods) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
            (obj,method,args)->methods.get(method.getName())));
    }

    private InputFile file(Path dir,String id,String source) {
        return stub(InputFile.class,Map.of("uri",dir.resolve(id).toUri(),"relativePath",id,"contents",source));
    }

    @Test void writesLocalEvidenceForSelectedSources(@TempDir Path dir) throws Exception {
        String code="from qiskit import QuantumCircuit\nq=QuantumCircuit(1)\nq.h(0)";
        var files=List.of(file(dir,"bell.py",code),file(dir,".venv/ignored.py",code),file(dir,"other.py","x=5"));
        var fs=stub(FileSystem.class,Map.of("predicates",stub(FilePredicates.class,Map.of()),
            "inputFiles",files,"workDir",dir.toFile()));
        Map<String,Object> measureMethods=new HashMap<>();
        var measure=stub(NewMeasure.class,measureMethods);
        for (String method:List.of("forMetric","on","withValue")) measureMethods.put(method,measure);
        new MeasurementPlugin.Export().execute(stub(SensorContext.class,Map.of("fileSystem",fs,"newMeasure",measure,
            "config",stub(org.sonar.api.config.Configuration.class,Map.of("get",Optional.empty())))));
        try (var paths=Files.list(dir)) {
            String s=Files.readString(paths.findFirst().orElseThrow());
            assertTrue(s.contains("bell.py"));
            assertTrue(s.contains("\tNPUE\tc0\tRESOLVED\t1\t"));
            assertFalse(s.contains("ignored.py"));
            assertFalse(s.contains("other.py"));
        }
    }

    @Test void registration() {
        var ctx=new RulesDefinition.Context();
        new ScannerProjection.Rules().define(ctx);
        assertEquals(13,ctx.repository(ScannerProjection.REPOSITORY).rules().size());
        var metrics=new ScannerProjection.Counts().getMetrics();
        assertEquals(43,metrics.stream().map(m->m.getKey()).distinct().count());
    }

    @Test void ambiguousAndMissingValuesNotPublished() {
        var analyzer=new QualityAnalyzer();
        var report=analyzer.analyze(new org.sonarsource.plugins.qiskit.parsing.SourceDocument("case.py",
            "from qiskit import QuantumCircuit\nx=QuantumCircuit(1); y=QuantumCircuit(2)\nx.h(0); y.h(0)"));
        var result=ScannerProjection.scalars(report);
        assertFalse(result.containsKey("CW"));
        assertEquals(0,result.get("IRQ_MODIF_NIRQ"));
        assertEquals(1,result.get("IRQ_ANALIZ_NIRQ"));
    }
}
