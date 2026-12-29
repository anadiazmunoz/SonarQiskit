package org.sonarsource.plugins.qiskit.quality;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.sonar.api.Plugin;
import org.sonar.api.batch.fs.InputFile;
import org.sonar.api.batch.sensor.*;
import org.sonarsource.plugins.qiskit.parser.QiskitProjectDetector;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.SemanticAnalyzer;

/** Project evidence is always written. Only single-file selections have a file projection. */
public final class MeasurementPlugin implements Plugin {
    public void define(Context context) { context.addExtensions(Export.class,ScannerProjection.Counts.class,ScannerProjection.Rules.class); }

    public static final class Export implements Sensor {
        public void describe(SensorDescriptor d) { d.name("SonarQiskit").onlyOnLanguage("py"); }

        private Path local(Path base,String name) throws IOException {
            Path root=base.toRealPath();
            Path path=root.resolve(name).toRealPath();
            if (!path.startsWith(root) || !Files.isRegularFile(path))
                throw new IOException("Expected a local project file");
            return path;
        }

        public void execute(SensorContext context) {
            var fs=context.fileSystem();
            var p=fs.predicates();
            Map<String,InputFile> files=new TreeMap<>();
            Map<String,SourceDocument> docs=new TreeMap<>();
            try {
                boolean project="true".equals(context.config().get("sonar.qiskit.project").orElse("false"));
                for (InputFile file:fs.inputFiles(p.and(p.hasLanguage("py"),p.hasType(InputFile.Type.MAIN)))) {
                    if (QiskitProjectDetector.isExcludedPath(file.uri().getPath())) continue;
                    String text=file.contents();
                    if (!project && !QiskitProjectDetector.isQiskitSource(text)) continue;
                    String id=file.relativePath();
                    if (!id.endsWith(".py")) continue;
                    String module=id.substring(0,id.length()-3).replace('/','.');
                    files.put(module,file);
                    if (docs.putIfAbsent(module,new SourceDocument(id,text))!=null)
                        throw new IllegalArgumentException("Ambiguous module "+module);
                }
                if (docs.isEmpty()) return;
                var config=context.config();
                var catalog=config.get("sonar.qiskit.catalog");
                var review=config.get("sonar.qiskit.review");
                Path root=catalog.isPresent() || review.isPresent() ? fs.baseDir().toPath() : null;
                var settings=MeasurementInputs.context(catalog.isPresent() ?
                    ApiCatalog.read(local(root,catalog.get())) : Map.of(),config.get("sonar.qiskit.requiredSeeds").orElse(""));
                var analyzer=new SemanticAnalyzer();
                var input=docs.values().iterator().next();
                var selection=docs.size()==1 ? analyzer.analyze(input) : analyzer.analyze(docs);
                String report=MeasurementInputs.measure(selection,settings,review.isPresent()?local(root,review.get()):null);
                Path output=Files.createTempFile(fs.workDir().toPath(),"sonarqiskit-",".tsv");
                Files.writeString(output,report);
                if (docs.size()==1)
                    ScannerProjection.publish(context,files.values().iterator().next(),input.text,report);
            } catch (IOException e) { throw new UncheckedIOException(e); }
        }
    }
}
