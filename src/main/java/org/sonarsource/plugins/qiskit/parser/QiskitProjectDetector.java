package org.sonarsource.plugins.qiskit.parser;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.sonarsource.plugins.qiskit.parsing.ParseResult;
import org.sonarsource.plugins.qiskit.parsing.PythonParser;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;

/**
 * Detector de proyectos y archivos Qiskit a partir del código fuente.
 * Cumple con el requisito de no decidir por el nombre del archivo y reconocer
 * imports con alias, así como la utilización de tipos y funciones de Qiskit.
 * Filtra también rutas generadas o de entornos virtuales (.venv, target, etc.).
 */
public final class QiskitProjectDetector {

    private static final Set<String> EXCLUDED_PATH_SEGMENTS = new HashSet<>(Arrays.asList(
        ".venv", "venv", "env", "node_modules", "target", "build", "dist", ".git", ".scannerwork", "__pycache__"
    ));

    private QiskitProjectDetector() {
        // Utility class
    }

    public static boolean isExcludedPath(String path) {
        if (path == null) return false;
        String normalized = path.replace('\\', '/').toLowerCase();
        for (String segment : EXCLUDED_PATH_SEGMENTS) {
            if (normalized.contains("/" + segment + "/") || normalized.startsWith(segment + "/") || normalized.endsWith("/" + segment)) {
                return true;
            }
        }
        return false;
    }

    /** Automatic selection only. An API spelling cannot establish SDK identity. */
    public static boolean isQiskitSource(String content) {
        if (content == null || !content.contains("qiskit")) return false;
        var parsed = new PythonParser().parse(new SourceDocument("input.py", content));
        if (parsed.root.isEmpty()) return false;
        Set<String> roots = new HashSet<>();
        collect(parsed.root.get(), roots);
        return roots.equals(Set.of("qiskit"));
    }

    private static void collect(ParseResult.Node node, Set<String> roots) {
        if (node.kind == ParseResult.Kind.UNSUPPORTED && node.value.equals("import")) {
            roots.add("ambiguous");
        }
        if (node.kind == ParseResult.Kind.BIND_IMPORT) {
            // The imported path, not its local alias, determines the SDK.
            String root = node.last().value.split("[.]", 2)[0];
            if (root.equals("qiskit") || root.equals("braket") || root.equals("pennylane")) {
                roots.add(root);
            }
        }
        for (var child : node.children) collect(child, roots);
    }
}
