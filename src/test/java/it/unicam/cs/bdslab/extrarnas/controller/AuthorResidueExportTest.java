package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.parser.models.BondType;
import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter.OutputFormat.BPSEQ;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthorResidueExportTest {
    private static final String BASENAME = "TEST_3_1";

    @TempDir
    Path workspace;

    @BeforeEach
    void writeReference() throws IOException {
        Files.writeString(workspace.resolve("TEST.pdb"), """
                ATOM      1  C1'   A 3  -1      10.000  10.000  10.000  1.00  0.00           C
                ATOM      2  C1'   C 3   2      11.000  11.000  11.000  1.00  0.00           C
                ATOM      3  C1'   G 3   4      12.000  12.000  12.000  1.00  0.00           C
                ATOM      4  C1'   U 3   4A     13.000  13.000  13.000  1.00  0.00           C
                END
                """);
    }

    @Test
    void bpnetRemapsUsingAuthorColumnsAndDropsTheReversePair() throws IOException {
        writeBpnet("""
                # serial | author number | nucleotide | insertion code | chain
                1 -1 A ? 3  3 4 U A 3 W:WC BP 0.22
                2 4 G ? 3
                3 4 U A 3  1 -1 A ? 3 W:WC BP 0.22
                """);

        var exporter = ExtendedBPSEQExportController.getInstance();
        assertEquals(1, exporter.loadStructures(TOOL.BPNET, workspace).getFirst().structure().getPairs().size());
        assertBpseq(TOOL.BPNET, List.of("1 A 4", "2 C 0", "3 G 0", "4 U 1"));
    }

    @Test
    void bpnetSkipsPairsWithAmbiguousInsertionCodes() throws IOException {
        writeBpnet("""
                1 -1 A ? 3  3 4 U ? 3 W:WC BP 0.22
                2 4 G ? 3
                3 4 U ? 3  1 -1 A ? 3 W:WC BP 0.22
                """);

        assertBpseq(TOOL.BPNET, List.of("1 A 0", "2 C 0", "3 G 0", "4 U 0"));
    }

    @Test
    void mcAnnotateDistinguishesTheInsertedResidueInPairsAndStackings() throws IOException {
        Path folder = Files.createDirectory(workspace.resolve("mc-annotate-output"));
        Files.writeString(folder.resolve(BASENAME + ".txt"), """
                Residue conformations ---
                '3'-1 : A C3p_endo anti
                '3'4 : G C3p_endo anti
                '3'4.A : U C3p_endo anti
                Adjacent stackings ---
                Non-Adjacent stackings ---
                '3'4-'3'4.A : inward
                Number of stackings = 1
                Number of adjacent stackings = 0
                Number of non adjacent stackings = 1
                Base-pairs ---
                '3'-1-'3'4.A : A-U Ww/Ww pairing antiparallel cis XX
                """);

        var structure = ExtendedBPSEQExportController.getInstance()
                .loadStructures(TOOL.MC_ANNOTATE, workspace).getFirst().structure();
        assertEquals(2, structure.getPairs().size());
        assertTrue(structure.getPairs().stream().anyMatch(pair ->
                pair.getType() == BondType.STACKING && pair.getPos1() == 2 && pair.getPos2() == 3));
        assertBpseq(TOOL.MC_ANNOTATE, List.of("1 A 4", "2 C 0", "3 G 0", "4 U 1"));
    }

    private void writeBpnet(String annotations) throws IOException {
        Path folder = Files.createDirectory(workspace.resolve("bpnet-output"));
        Files.writeString(folder.resolve(BASENAME + ".test.out"), annotations);
    }

    private void assertBpseq(TOOL tool, List<String> expected) throws IOException {
        assertEquals(1, ExtendedBPSEQExportController.getInstance().exportForTool(tool, workspace, BPSEQ, null));
        assertEquals(expected, Files.readAllLines(workspace.resolve("output").resolve(BASENAME + "_" + tool.name() + ".bpseq.txt")));
    }
}
