package org.sonarsource.plugins.qiskit.quality;

import java.nio.file.*;

import java.util.Map;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.SemanticAnalyzer;

/** Independent file selections. Specimens are never executed. */
public final class Measure {
    public static void main(String[] args) throws Exception {
        if (args.length<2) throw new IllegalArgumentException(
            "Measure OUTPUT [--catalog FILE] [--require-transpiler-seed | --seeds LIST] [--review FILE] INPUT...");
        Path output=Files.createDirectories(Path.of(args[0]));
        int start=1;
        Map<String,ModifiabilityRules.ApiEvidence> catalog=Map.of();
        if (args[start].equals("--catalog")) {
            if (args.length<4) throw new IllegalArgumentException("Expected catalog path and Python input");
            catalog=ApiCatalog.read(Path.of(args[start+1]));
            start+=2;
        }
        boolean seeded=start<args.length && args[start].equals("--require-transpiler-seed");
        if (seeded) start++;
        String seeds=seeded?"TRANSPILER":"";
        if (!seeded && start+1<args.length && args[start].equals("--seeds")) {
            seeds=args[start+1];
            start+=2;
        }
        Path review=null;
        if (start+1<args.length && args[start].equals("--review")) {
            review=Path.of(args[start+1]);
            start+=2;
        }
        if (start>=args.length) throw new IllegalArgumentException("Expected Python input");
        var context=MeasurementInputs.context(catalog,seeds);
        if (args[start].equals("--project")) {
            if (start+2!=args.length) throw new IllegalArgumentException("--project expects one source directory");
            Path root=Path.of(args[start+1]).toRealPath();
            Map<String,SourceDocument> docs=new java.util.TreeMap<>();
            try (var paths=Files.walk(root)) {
                for (Path path:(Iterable<Path>)paths::iterator) {
                    if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) continue;
                    String id=root.relativize(path).toString().replace(java.io.File.separatorChar,'/');
                    if (!id.endsWith(".py") || org.sonarsource.plugins.qiskit.parser.QiskitProjectDetector.isExcludedPath(id)) continue;
                    String module=id.substring(0,id.length()-3).replace('/','.');
                    if (docs.size()>=64 || Files.size(path)>8_000_000 ||
                            docs.putIfAbsent(module,new SourceDocument(id,Files.readString(path)))!=null)
                        throw new IllegalArgumentException("Invalid project selection or project limit");
                }
            }
            if (docs.isEmpty()) throw new IllegalArgumentException("No selected sources");
            var analyzer=new SemanticAnalyzer();
            var program=docs.size()==1 ? analyzer.analyze(docs.values().iterator().next()) : analyzer.analyze(docs);
            Files.writeString(output.resolve("project.tsv"),MeasurementInputs.measure(program,context,review),
                StandardOpenOption.CREATE_NEW);
            return;
        }
        for (int i=start;i<args.length;i++) {
            Path path=Path.of(args[i]);
            String id=path.getFileName().toString();
            var doc=new SourceDocument(id,Files.readString(path));
            String report=MeasurementInputs.measure(new SemanticAnalyzer().analyze(doc),context,review);
            Files.writeString(output.resolve(id+".tsv"),report,StandardOpenOption.CREATE_NEW);
        }
    }
}
