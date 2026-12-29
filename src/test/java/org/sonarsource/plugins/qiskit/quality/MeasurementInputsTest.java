package org.sonarsource.plugins.qiskit.quality;

import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument;
import org.sonarsource.plugins.qiskit.semantic.SemanticAnalyzer;
import static org.junit.jupiter.api.Assertions.*;

class MeasurementInputsTest {
    @TempDir Path temp;

    @Test void reviewIsBoundToOneUnresolvedSiteAndSelection() throws Exception {
        var c=MeasurementInputs.context(Map.of(),"");
        var p=new SemanticAnalyzer().analyze(new SourceDocument("case.py",
            "from qiskit import QuantumCircuit as C\na=C(1)\nb=C(1)\na.append(b,[0])\n"));
        String[] row=MeasurementInputs.measure(p,c,null).lines().map(l->l.split("\t",-1))
            .filter(r->r[4].equals("QCR04")).findFirst().orElseThrow();
        String id=row[10].split(" ",2)[0];
        String header="review-v1\t"+row[0]+"\tmanual\n";
        String fact=id+"\tSTRUCTURAL_INTEGRATION\ttrue\n";
        Path path=temp.resolve("review");
        Files.writeString(path,header+fact);
        assertTrue(MeasurementInputs.measure(p,c,path).contains("QCR04\tcase.py\tVIOLATION"));
        for (String invalid:new String[]{header+fact+fact,header+fact.replace(id,"missing"),
                header+fact.replace("true","yes"),header.replace(row[0],"0".repeat(64))+fact,
                header+fact.replace("STRUCTURAL_INTEGRATION","CONFIGURABLE_SEED")}) {
            Files.writeString(path,invalid);
            assertThrows(Exception.class,()->MeasurementInputs.measure(p,c,path));
        }
    }

    @Test void seedContextIsExplicit() {
        assertFalse(MeasurementInputs.context(Map.of(),"").reproducibility);
        assertEquals(2,MeasurementInputs.context(Map.of(),"SIMULATOR,TRANSPILER").requiredSeeds.size());
        assertThrows(IllegalArgumentException.class,()->MeasurementInputs.context(Map.of(),"SIMULATOR,SIMULATOR"));
        assertThrows(IllegalArgumentException.class,()->MeasurementInputs.context(Map.of(),"invalid"));
    }
}
