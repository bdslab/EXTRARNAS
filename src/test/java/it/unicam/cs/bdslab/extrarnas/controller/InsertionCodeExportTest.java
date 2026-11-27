package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter.OutputFormat.BPSEQ;
import static org.junit.jupiter.api.Assertions.*;

class InsertionCodeExportTest {
    @Test
    void exportsDssrPairWithTerminalGtpFromLocalPdb(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("4PLX.pdb"), """
                HETATM 1627  PG  GTP B   1     -44.890  99.572  44.928  1.00236.92           P
                ATOM   2000  C1'   C B  55      10.000  10.000  10.000  1.00  0.00           C
                END
                """);
        var raw = Files.createDirectory(workspace.resolve("x3dna-output"));
        Files.writeString(raw.resolve("4PLX_B_1_dssr.json"), """
                {"pairs":[{"nt1":"B.GTP1","nt2":"B.C55","LW":"cWW"}]}
                """);
        ExtendedBPSEQExportController.getInstance().exportForTool(TOOL.X3DNA, workspace, BPSEQ, null);
        assertEquals(List.of("1 G 2", "2 C 1"),
                Files.readAllLines(workspace.resolve("output/4PLX_B_1_X3DNA.bpseq.txt")));
    }

    @Test
    void authorNumbersSurviveUnorderedPairsAndRepeatedInsertions(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("TEST.pdb"), """
                ATOM      1  C1'   A A  -1      10.000  10.000  10.000  1.00  0.00           C
                ATOM      2  C1'   G A 190      11.000  11.000  11.000  1.00  0.00           C
                ATOM      3  C1'   C A 190A     12.000  12.000  12.000  1.00  0.00           C
                ATOM      4  C1'   U A 190B     13.000  13.000  13.000  1.00  0.00           C
                END
                """);
        var dssr = Files.createDirectory(workspace.resolve("x3dna-output"));
        Files.writeString(dssr.resolve("TEST_A_1_dssr.json"), """
                {"pairs":[{"nt1":"A.G190","nt2":"A.C190^A","LW":"cWW"},
                          {"nt1":"A.A-1","nt2":"A.U190^B","LW":"cWW"}]}
                """);
        var exporter = ExtendedBPSEQExportController.getInstance();
        exporter.exportForTool(TOOL.X3DNA, workspace, BPSEQ, null);
        assertEquals(List.of("1 A 4", "2 G 3", "3 C 2", "4 U 1"),
                Files.readAllLines(workspace.resolve("output/TEST_A_1_X3DNA.bpseq.txt")));
    }
}
