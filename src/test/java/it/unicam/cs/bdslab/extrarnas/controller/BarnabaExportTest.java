package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter.OutputFormat.BPSEQ;
import static it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter.OutputFormat.EXTENDED_BPSEQ;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BarnabaExportTest {
    @Test
    void remapsCompactedResiduesAndOmitsAmbiguousLegacyPairs(@TempDir Path workspace) throws IOException {
        Files.writeString(workspace.resolve("TEST.pdb"), """
                ATOM      1  C1'   A A  -5      10.000  10.000  10.000  1.00  0.00           C
                ATOM      2  C1'   U A   9      11.000  11.000  11.000  1.00  0.00           C
                ATOM      3  C1'   C A   9A     12.000  12.000  12.000  1.00  0.00           C
                ATOM      4  C1'   G A  12      13.000  13.000  13.000  1.00  0.00           C
                END
                """);
        Path rawOutput = Files.createDirectory(workspace.resolve("barnaba-output"));
        Files.writeString(rawOutput.resolve("TEST_1_A.pdb.ANNOTATE.pairing.out"), """
                # sequence A_-5_0-U_9_0-C_9_0-G_12_0
                A_-5_0 U_9_0 WCc
                A_-5_0 G_12_0 WWc
                """);

        var controller = ExtendedBPSEQExportController.getInstance();
        var prepared = controller.loadStructures(TOOL.BARNABA, workspace).getFirst().structure();
        assertEquals("AUCG", prepared.getSequence());
        assertEquals(1, prepared.getPairs().size());
        assertEquals(3, prepared.getPairs().getFirst().getPos2());
        Path result = workspace.resolve("output/TEST_1_A_BARNABA.bpseq.txt");
        assertEquals(1, controller.exportForTool(TOOL.BARNABA, workspace, BPSEQ, null));
        assertEquals(List.of("1 A 4", "2 U 0", "3 C 0", "4 G 1"), Files.readAllLines(result));

        Files.writeString(rawOutput.resolve("TEST_1_A.compact.pdb.ANNOTATE.pairing.out"), """
                # residue-map 1 -5
                # residue-map 2 9
                # residue-map 3 9 A
                # residue-map 4 12
                # sequence A_1_0-U_2_0-C_3_0-G_4_0
                A_1_0 U_2_0 WCc
                A_1_0 C_3_0 HWc
                C_3_0 G_4_0 WCc
                """);
        assertEquals(1, controller.exportForTool(TOOL.BARNABA, workspace, BPSEQ, EXTENDED_BPSEQ));
        assertEquals(List.of("1 A 2", "2 U 1", "3 C 4", "4 G 3"), Files.readAllLines(result));
        List<String> extended = Files.readAllLines(workspace.resolve("output/TEST_1_A_BARNABA.bpseqe.txt"));
        int column = Arrays.asList(extended.getFirst().split("\\s+")).indexOf("cWH");
        assertEquals("3", extended.get(1).split("\\s+")[column]);
    }
}
