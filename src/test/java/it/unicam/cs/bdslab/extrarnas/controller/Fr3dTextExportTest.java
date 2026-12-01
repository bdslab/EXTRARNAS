package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter.OutputFormat.BPSEQ;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Fr3dTextExportTest {
    @TempDir
    Path workspace;

    @Test
    void exportsSignedNumbersAndInsertionsWithOptionalUnitFields() throws IOException {
        writeOutput(String.join("\r\n",
                "TEST|1|a|G|190\tcWW\tTEST|1|a|C|190||X|A|1_555\t0",
                "TEST|1|a|C|190||X|A|1_555\tcWW\tTEST|1|a|G|190\t0",
                "",
                "TEST|1|a|A|-1\tcWW\tTEST|1|a|U|190|||B\t0",
                "TEST|1|a|A|999\tncWW\tTEST|1|a|G|190\t0"));

        var exporter = ExtendedBPSEQExportController.getInstance();
        var items = exporter.loadStructures(TOOL.FR3D, workspace);
        assertEquals(1, items.size());
        assertEquals("TEST_a_1", items.getFirst().baseName());
        assertEquals(2, items.getFirst().structure().getPairs().size());
        assertEquals(1, exporter.exportForTool(TOOL.FR3D, workspace, BPSEQ, null));
        assertEquals(List.of("1 A 4", "2 G 3", "3 C 2", "4 U 1"),
                Files.readAllLines(workspace.resolve("output/TEST_a_1_FR3D.bpseq.txt")));
    }

    @Test
    void reportsFileAndUnitWhenAnAuthorResidueDoesNotMap() throws IOException {
        writeOutput("TEST|1|a|G|190\tcWW\tTEST|1|a|C|190|||Z\t0\n");
        var exception = assertThrows(IOException.class,
                () -> ExtendedBPSEQExportController.getInstance().loadStructures(TOOL.FR3D, workspace));
        assertTrue(exception.getMessage().contains("TEST_a_1_basepair.txt"));
        assertTrue(exception.getMessage().contains("line 1, unit TEST|1|a|C|190|||Z"));
        assertTrue(exception.getMessage().contains("Unmapped author residue 190^Z"));
    }

    @Test
    void reportsLineOfMalformedInteraction() throws IOException {
        writeOutput("""
                TEST|1|a|G|190	cWW	TEST|1|a|C|190|||A	0
                TEST|1|a|G|190	cWW	TEST|1|a|C|190|||A
                """);
        var exception = assertThrows(IOException.class,
                () -> ExtendedBPSEQExportController.getInstance().loadStructures(TOOL.FR3D, workspace));
        assertTrue(exception.getMessage().contains("TEST_a_1_basepair.txt"));
        assertTrue(exception.getMessage().contains("line 2, column"));
    }

    private void writeOutput(String output) throws IOException {
        Files.writeString(workspace.resolve("TEST.pdb"), """
                ATOM      1  C1'   A a  -1      10.000  10.000  10.000  1.00  0.00           C
                ATOM      2  C1'   G a 190      11.000  11.000  11.000  1.00  0.00           C
                ATOM      3  C1'   C a 190A     12.000  12.000  12.000  1.00  0.00           C
                ATOM      4  C1'   U a 190B     13.000  13.000  13.000  1.00  0.00           C
                END
                """);
        Path folder = Files.createDirectory(workspace.resolve("fr3d-output"));
        Files.writeString(folder.resolve("TEST_a_1_basepair.txt"), output);
    }
}
