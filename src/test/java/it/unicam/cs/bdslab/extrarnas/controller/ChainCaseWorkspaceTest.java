package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.models.StructureInfo;
import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
            var name = new PreprocessedStructureName("TEST", chain);
            assertTrue(names.add(name.disambiguatedBaseName().toUpperCase(Locale.ROOT)));
            assertEquals(name, PreprocessedStructureName.parse(name.disambiguatedBaseName()).orElseThrow());
        }
        assertEquals("TEST-lower-2_AbC", new PreprocessedStructureName("TEST", "AbC").disambiguatedBaseName());
        assertTrue(PreprocessedStructureName.parse("TEST-lower-3_AbC").isEmpty());
        assertEquals("A-upper", PreprocessedStructureName.parse("TEST_A-upper").orElseThrow().chain());
    }

    @Test
    void exportsBothChainsAndIgnoresTheSupersededRawFile(@TempDir Path workspace) throws Exception {
        var source = workspace.resolve("CustomRNA.pdb");
        Files.writeString(source, """
                ATOM      1  C1'   G A   1      10.000  10.000  10.000  1.00  0.00           C
                ATOM      2  C1'   U A   2      11.000  11.000  11.000  1.00  0.00           C
                TER
                ATOM      3  C1'   A a   3      12.000  12.000  12.000  1.00  0.00           C
                ATOM      4  C1'   U a   4      13.000  13.000  13.000  1.00  0.00           C
                END
                """);
        var bioJava = BioJavaController.getInstance();
        var selected = bioJava.filterChains(source, "a");
        assertEquals(1, selected.size());
        assertTrue(selected.getFirst().caseConflict());

        var inputs = Files.createDirectory(workspace.resolve("preprocessed"));
        for (var entry : bioJava.filterChains(source, "*")) {
            String chain = entry.structure().getChains().getFirst().getName();
            var name = new PreprocessedStructureName("CustomRNA", chain);
            bioJava.save(entry.structure(), inputs.resolve(name.disambiguatedBaseName()));
        }
        Files.writeString(inputs.resolve("CustomRNA_a.pdb"), "legacy");
        Files.writeString(inputs.resolve("CustomRNA_a.cif"), "legacy");
        var structures = PreprocessedStructureStore.list(inputs);
        assertEquals(List.of("A", "a"), structures.stream().map(StructureInfo::getChain).toList());

        var raw = Files.createDirectory(workspace.resolve("x3dna-output"));
        Files.writeString(raw.resolve("CustomRNA_a_dssr.json"),
                "{\"pairs\":[{\"nt1\":\"A.G1\",\"nt2\":\"A.U2\",\"LW\":\"cWW\"}]}");
        Files.writeString(raw.resolve("CustomRNA-upper_A_dssr.json"),
                "{\"pairs\":[{\"nt1\":\"A.G1\",\"nt2\":\"A.U2\",\"LW\":\"cWW\"}]}");
        Files.writeString(raw.resolve("CustomRNA-lower_a_dssr.json"),
                "{\"pairs\":[{\"nt1\":\"a.A3\",\"nt2\":\"a.U4\",\"LW\":\"cWW\"}]}");
        assertEquals(2, ExtendedBPSEQExportController.getInstance().exportForTool(TOOL.X3DNA, workspace, BPSEQ, null));
        assertEquals(List.of("1 G 2", "2 U 1"),
                Files.readAllLines(workspace.resolve("output/CUSTOMRNA-upper_A_X3DNA.bpseq.txt")));
        assertEquals(List.of("1 A 2", "2 U 1"),
                Files.readAllLines(workspace.resolve("output/CUSTOMRNA-lower_a_X3DNA.bpseq.txt")));

        PreprocessedStructureStore.delete(inputs, structures.get(1));
        assertEquals(List.of("A"), PreprocessedStructureStore.list(inputs).stream().map(StructureInfo::getChain).toList());
        assertTrue(Files.exists(inputs.resolve("CustomRNA-upper_A.cif")));
        assertFalse(Files.exists(inputs.resolve("CustomRNA-lower_a.cif")));
        assertFalse(Files.exists(inputs.resolve("CustomRNA_a.cif")));
    }
}
