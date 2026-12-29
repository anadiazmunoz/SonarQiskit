package org.sonarsource.plugins.qiskit.quality;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.sonarsource.plugins.qiskit.quality.ModifiabilityRules.*;

/** Pinned SDK evidence or an explicit replacement. No network retrieval. */
public final class ApiCatalog {
    private ApiCatalog() {}

    // SDK only. Do not infer entries for Aer, dotted subpackages or similarly named objects.
    static Map<String,ApiEvidence> sdk() {
        return Bundled.DATA;
    }

    private static final class Bundled {
        static final Map<String,ApiEvidence> DATA=load();
        private static Map<String,ApiEvidence> load() {
            try (var stream=ApiCatalog.class.getResourceAsStream("/META-INF/sdk-"+ModelConfig.API+".tsv")) {
                if (stream==null) throw new IOException("Missing SDK catalog");
                return parse(new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8)));
            } catch (IOException e) { throw new UncheckedIOException(e); }
        }
    }

    public static Map<String,ApiEvidence> read(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file)>4_000_000)
            throw new IOException("Catalog must be a regular file within the input size limit");
        try (var reader=Files.newBufferedReader(file)) { return parse(reader); }
    }

    private static Map<String,ApiEvidence> parse(BufferedReader reader) throws IOException {
        Map<String,ApiEvidence> rows=new TreeMap<>();
        if (!"symbol\tversion\tvisibility\tlifecycle\treplacement\tdocumentation".equals(reader.readLine()))
            throw new IOException("Invalid catalog header");
        for (String line;(line=reader.readLine())!=null;) {
            String[] x=line.split("\\t",-1);
            if (x.length!=6 || rows.size()>=10000) throw new IOException("Invalid catalog row");
            ApiEvidence item=new ApiEvidence(x[0],x[1],x[5],Visibility.valueOf(x[2]),
                Lifecycle.valueOf(x[3]),Truth.valueOf(x[4]));
            if (!item.verified(ModelConfig.API) || rows.putIfAbsent(item.symbol,item)!=null)
                throw new IOException("Unverified or duplicate entry: "+item.symbol);
        }
        if (rows.isEmpty()) throw new IOException("Empty catalog");
        return Map.copyOf(rows);
    }
}
