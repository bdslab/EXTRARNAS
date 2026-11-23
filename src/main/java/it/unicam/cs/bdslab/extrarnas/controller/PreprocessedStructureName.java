package it.unicam.cs.bdslab.extrarnas.controller;

import java.util.Optional;
import java.util.regex.Pattern;

/** A workspace filename carries the one-based number of the BioJava model. */
record PreprocessedStructureName(String pdbId, String chain, int modelIndex) {
    private static final Pattern NAME = Pattern.compile("([^_]+)_(.+)_([1-9][0-9]*)");

    int modelNumber() {
        return modelIndex + 1;
    }

    String baseName() {
        return pdbId + "_" + chain + "_" + modelNumber();
    }

    static Optional<PreprocessedStructureName> parse(String baseName) {
        var match = NAME.matcher(baseName);
        if (!match.matches()) return Optional.empty();
        try {
            int modelNumber = Integer.parseInt(match.group(3));
            return Optional.of(new PreprocessedStructureName(match.group(1), match.group(2), modelNumber - 1));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
