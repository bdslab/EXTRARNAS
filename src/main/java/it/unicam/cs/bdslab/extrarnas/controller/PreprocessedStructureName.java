package it.unicam.cs.bdslab.extrarnas.controller;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/** A workspace filename preserves the PDB identifier and the exact author chain. */
record PreprocessedStructureName(String pdbId, String chain) {
    private static final Pattern NAME =
            Pattern.compile("([A-Za-z0-9]{4})(-upper|-lower(?:-[1-9][0-9]*)*)?_(.+)");

    String baseName() {
        return pdbId + "_" + chain;
    }

    String disambiguatedBaseName() {
        // Put the case qualifier next to the fixed-width PDB ID so it cannot be part of the author's chain.
        return pdbId + caseSuffix() + "_" + chain;
    }

    PreprocessedStructureName withUppercasePdbId() {
        return new PreprocessedStructureName(pdbId.toUpperCase(Locale.ROOT), chain);
    }

    static Set<String> caseConflicts(Collection<String> chains) {
        var groups = new HashMap<String, Set<String>>();
        for (String chain : chains) {
            groups.computeIfAbsent(chain.toUpperCase(Locale.ROOT), key -> new HashSet<>()).add(chain);
        }
        var conflicts = new HashSet<String>();
        for (Set<String> group : groups.values()) {
            if (group.size() > 1) conflicts.addAll(group);
        }
        return conflicts;
    }

    private String caseSuffix() {
        var lowerPositions = new StringJoiner("-");
        boolean hasUpperCase = false;
        for (int i = 0; i < chain.length(); i++) {
            char letter = chain.charAt(i);
            if (letter >= 'a' && letter <= 'z') {
                lowerPositions.add(Integer.toString(i + 1));
            } else if (letter >= 'A' && letter <= 'Z') {
                hasUpperCase = true;
            }
        }
        if (lowerPositions.length() == 0) return "-upper";
        return hasUpperCase ? "-lower-" + lowerPositions : "-lower";
    }

    static Optional<PreprocessedStructureName> parse(String baseName) {
        var match = NAME.matcher(baseName);
        if (!match.matches()) return Optional.empty();
        var name = new PreprocessedStructureName(match.group(1), match.group(3));
        String suffix = match.group(2);
        return suffix == null || suffix.equals(name.caseSuffix()) ? Optional.of(name) : Optional.empty();
    }
}
