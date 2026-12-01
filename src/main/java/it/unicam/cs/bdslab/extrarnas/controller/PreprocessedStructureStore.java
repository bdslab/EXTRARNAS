package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.models.StructureInfo;
import it.unicam.cs.bdslab.extrarnas.models.StructureStatus;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class PreprocessedStructureStore {

    private PreprocessedStructureStore() {
    }

    static List<StructureInfo> list(Path preprocessedFolder) throws IOException {
        if (!Files.isDirectory(preprocessedFolder)) {
            return List.of();
        }

        List<StructureInfo> result = new ArrayList<>();
        Set<PreprocessedStructureName> listed = new HashSet<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(preprocessedFolder, "*.pdb")) {
            for (Path file : files) {
                String fileName = file.getFileName().toString();
                String baseName = fileName.substring(0, fileName.length() - 4);
                PreprocessedStructureName.parse(baseName).filter(name -> listed.add(name.withUppercasePdbId())).ifPresent(name ->
                        result.add(new StructureInfo(name.pdbId(), name.chain(),
                                Integer.toString(name.modelNumber()), preprocessedFolder.toString(),
                                StructureStatus.LOADED)));
            }
        }

        result.sort(Comparator.comparing(StructureInfo::getName)
                .thenComparing(StructureInfo::getChain)
                .thenComparingInt(s -> Integer.parseInt(s.getModel())));
        return result;
    }

    static void delete(Path preprocessedFolder, StructureInfo structure) throws IOException {
        Path normalizedFolder = preprocessedFolder.toAbsolutePath().normalize();
        String baseName = structure.getName() + "_" + structure.getChain();
        String modelBaseName = baseName + "_" + structure.getModel();
        Path pdbFile = normalizedFolder.resolve(modelBaseName + ".pdb").normalize();
        Path cifFile = normalizedFolder.resolve(modelBaseName + ".cif").normalize();

        if (!normalizedFolder.equals(pdbFile.getParent()) || !normalizedFolder.equals(cifFile.getParent())) {
            throw new IOException("Invalid preprocessed structure path: " + baseName);
        }

        var name = PreprocessedStructureName.parse(modelBaseName)
                .map(PreprocessedStructureName::withUppercasePdbId)
                .orElseThrow(() -> new IOException("Invalid preprocessed structure name: " + modelBaseName));
        if (!Files.isDirectory(normalizedFolder)) return;

        // Compare actual directory entries by author chain, because Windows resolves aliases by case.
        try (DirectoryStream<Path> files = Files.newDirectoryStream(normalizedFolder, "*.{pdb,cif}")) {
            for (Path file : files) {
                String filename = file.getFileName().toString();
                String stem = filename.substring(0, filename.length() - 4);
                if (Files.isRegularFile(file) && PreprocessedStructureName.parse(stem)
                        .map(PreprocessedStructureName::withUppercasePdbId).filter(name::equals).isPresent()) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }
}
