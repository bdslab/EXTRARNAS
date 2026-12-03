package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.models.StructureInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ModelNumberingTest {
    @Test
    void convertsUserSelectionsToBioJavaIndices() throws IOException {
        assertEquals(Set.of(0), BioJavaController.parseModelFilter("", 3));
        assertEquals(Set.of(0, 2), BioJavaController.parseModelFilter("1;3", 3));
        assertEquals(Set.of(0, 1, 2), BioJavaController.parseModelFilter("*", 3));
        for (String invalid : List.of("0", "-1", "4", "1;0")) {
            assertThrows(IOException.class, () -> BioJavaController.parseModelFilter(invalid, 3));
        }
    }

    @Test
    void guiImportUsesTheSameNumbersAsTheCsv(@TempDir Path temp) throws IOException {
        Path csv = temp.resolve("input.csv");
        Files.writeString(csv, "id,chain,model\n1YMO,A\n2K95,A,\n4PLX,A,2\n");
        var rows = IOController.getInstance().loadMoleculesFromCsv(csv);
        assertEquals(List.of("1", "1", "2"), rows.stream().map(StructureInfo::getModel).toList());
    }

    @Test
    void preservesModelAcrossSavingAndReloading() {
        var second = new PreprocessedStructureName("1YMO", "a_b", 1);
        assertEquals("1YMO_2_a_b", second.baseName());
        assertEquals(second, PreprocessedStructureName.parse(second.baseName()).orElseThrow());
        assertEquals(0, PreprocessedStructureName.parse("1YMO_1_A").orElseThrow().modelIndex());
        assertTrue(PreprocessedStructureName.parse("1YMO_0_A").isEmpty());
        assertTrue(PreprocessedStructureName.parse("1YMO_A_1").isEmpty());
        assertTrue(PreprocessedStructureName.parse("1YMO_a_b_2-lower").isEmpty());
        assertEquals("a-upper", PreprocessedStructureName.parse("1YMO_2_a-upper").orElseThrow().chain());
    }
}
