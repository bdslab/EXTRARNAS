package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.models.StructureInfo;
import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter.OutputFormat.BPSEQ;
import static org.junit.jupiter.api.Assertions.*;

class ChainCaseWorkspaceTest {
    @Test
    void distinguishesAllVariantsOfAMixedCaseChain() {
        var chains = List.of("AbC", "ABC", "abc", "abC", "aBC", "ABc", "Abc", "aBc", "V", "V");
        assertEquals(Set.copyOf(chains.subList(0, 8)), PreprocessedStructureName.caseConflicts(chains));
        Set<String> names = new HashSet<>();
        for (String chain : chains.subList(0, 8)) {
            var name = new PreprocessedStructureName("TEST", chain, 1);
            assertTrue(names.add(name.disambiguatedBaseName().toUpperCase(Locale.ROOT)));
            assertEquals(name, PreprocessedStructureName.parse(name.disambiguatedBaseName()).orElseThrow());
        }
        assertEquals("TEST_2-lower-2_AbC", new PreprocessedStructureName("TEST", "AbC", 1).disambiguatedBaseName());
        assertTrue(PreprocessedStructureName.parse("TEST_2-lower-3_AbC").isEmpty());
    }

    @Test
    void exportsBothChainsAndIgnoresTheSupersededRawFile(@TempDir Path workspace) throws Exception {
        var source = workspace.resolve("TEST.pdb");
        Files.writeString(source, """
                ATOM      1  C1'   G A   1      10.000  10.000  10.000  1.00  0.00           C
                ATOM      2  C1'   U A   2      11.000  11.000  11.000  1.00  0.00           C
                TER
                ATOM      3  C1'   A a   3      12.000  12.000  12.000  1.00  0.00           C
                ATOM      4  C1'   U a   4      13.000  13.000  13.000  1.00  0.00           C
                END
                """);
        var bioJava = BioJavaController.getInstance();
        var selected = bioJava.filterByModelAndChain(source, "a", "1");
        assertEquals(1, selected.size());
        assertTrue(selected.getFirst().caseConflict());

        var inputs = Files.createDirectory(workspace.resolve("preprocessed"));
        for (var entry : bioJava.filterByModelAndChain(source, "*", "1")) {
            String chain = entry.structure().getChains().getFirst().getName();
            var name = new PreprocessedStructureName("TEST", chain, entry.model());
            bioJava.save(entry.structure(), inputs.resolve(name.disambiguatedBaseName()));
        }
        Files.writeString(inputs.resolve("TEST_1_a.pdb"), "legacy");
        Files.writeString(inputs.resolve("TEST_1_a.cif"), "legacy");
        var structures = PreprocessedStructureStore.list(inputs);
        assertEquals(List.of("A", "a"), structures.stream().map(StructureInfo::getChain).toList());

        var raw = Files.createDirectory(workspace.resolve("x3dna-output"));
        Files.writeString(raw.resolve("TEST_1_a_dssr.json"),
                "{\"pairs\":[{\"nt1\":\"A.G1\",\"nt2\":\"A.U2\",\"LW\":\"cWW\"}]}");
        Files.writeString(raw.resolve("TEST_1-upper_A_dssr.json"),
                "{\"pairs\":[{\"nt1\":\"A.G1\",\"nt2\":\"A.U2\",\"LW\":\"cWW\"}]}");
        Files.writeString(raw.resolve("TEST_1-lower_a_dssr.json"),
                "{\"pairs\":[{\"nt1\":\"a.A3\",\"nt2\":\"a.U4\",\"LW\":\"cWW\"}]}");
        assertEquals(2, ExtendedBPSEQExportController.getInstance().exportForTool(TOOL.X3DNA, workspace, BPSEQ, null));
        assertEquals(List.of("1 G 2", "2 U 1"),
                Files.readAllLines(workspace.resolve("output/TEST_1-upper_A_X3DNA.bpseq.txt")));
        assertEquals(List.of("1 A 2", "2 U 1"),
                Files.readAllLines(workspace.resolve("output/TEST_1-lower_a_X3DNA.bpseq.txt")));

        Files.writeString(raw.resolve("TEST_A_1_dssr.json"), "{\"pairs\":[]}");
        var error = assertThrows(IOException.class,
                () -> ExtendedBPSEQExportController.getInstance().loadStructures(TOOL.X3DNA, workspace));
        assertEquals("Expected <ID>_<MODEL>_<CHAIN> with a positive model number: TEST_A_1", error.getMessage());

        PreprocessedStructureStore.delete(inputs, structures.get(1));
        assertEquals(List.of("A"), PreprocessedStructureStore.list(inputs).stream().map(StructureInfo::getChain).toList());
        assertTrue(Files.exists(inputs.resolve("TEST_1-upper_A.cif")));
        assertFalse(Files.exists(inputs.resolve("TEST_1-lower_a.cif")));
        assertFalse(Files.exists(inputs.resolve("TEST_1_a.cif")));
    }
}
