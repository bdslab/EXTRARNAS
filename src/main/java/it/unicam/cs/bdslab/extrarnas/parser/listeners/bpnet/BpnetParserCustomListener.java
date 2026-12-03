package it.unicam.cs.bdslab.extrarnas.parser.listeners.bpnet;

import it.unicam.cs.bdslab.extrarnas.parser.models.AuthorPair;
import it.unicam.cs.bdslab.extrarnas.parser.models.BondType;
import it.unicam.cs.bdslab.extrarnas.parser.models.ExtendedRNASecondaryStructure;
import it.unicam.cs.bdslab.extrarnas.parser.models.Pair;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses BPNet interactions using PDB residue identifiers.
 *
 * @author Francesco Palozzi
 */
public class BpnetParserCustomListener extends BpnetGrammarBaseListener {
    private final Map<SerialPair, AuthorPair> pairs = new LinkedHashMap<>();
    private final StringBuilder sequence = new StringBuilder();
    private BpnetGrammarParser.ResidueContext currentResidue;

    public List<AuthorPair> getPairs() {
        return List.copyOf(pairs.values());
    }

    /** Returns the structure indexed by BPNet's own serial numbers. */
    public ExtendedRNASecondaryStructure getStructure() {
        var builder = new ExtendedRNASecondaryStructure.Builder().setSequence(sequence.toString());
        pairs.forEach((serial, pair) -> builder.addPair(new Pair(serial.first() - 1, serial.second() - 1,
                pair.first().nucleotide().substring(0, 1), pair.second().nucleotide(), pair.type())));
        return builder.build();
    }

    @Override
    public void enterPairs(BpnetGrammarParser.PairsContext ctx) {
        currentResidue = ctx.residue();
        sequence.append(currentResidue.nucleotide.getText().charAt(0));
    }

    @Override
    public void enterPair(BpnetGrammarParser.PairContext ctx) {
        var partner = ctx.residue();
        int first = Integer.parseInt(currentResidue.serial.getText());
        int second = Integer.parseInt(partner.serial.getText());
        BondType type = getType(ctx.BOND().getText());

        // BPNet repeats interactions in both directions.
        if (!pairs.containsKey(new SerialPair(second, first, type))) {
            var key = new SerialPair(first, second, type);
            pairs.computeIfAbsent(key, ignored -> new AuthorPair(readResidue(currentResidue), readResidue(partner), type));
        }
    }

    private AuthorPair.Residue readResidue(BpnetGrammarParser.ResidueContext ctx) {
        String insertion = ctx.insertion.getText();
        return new AuthorPair.Residue(Integer.parseInt(ctx.number.getText()), insertion.equals("?") ? "" : insertion,
                ctx.nucleotide.getText(), "line " + ctx.getStart().getLine() + ", BPNet serial " + ctx.serial.getText());
    }

    private record SerialPair(int first, int second, BondType type) {
    }

    /**
     * Converts a bpnet bond string into an internal {@link BondType}.
     * <p>
     * The bond format is {@code edge1:edge2C} or {@code edge1:edge2T} (cis/trans).
     * Edges are converted using {@link #convertEdge(String)}.
     *
     * @param bond the raw bond string (e.g., "W:WC" or "H:SC")
     * @return the corresponding {@code BondType}
     */
    private BondType getType(String bond) {
        String edge1 = convertEdge(bond.substring(0, 1));
        String edge2 = convertEdge(bond.substring(2, 3));
        String orientation = bond.substring(3).toLowerCase();
        BondType bt = BondType.fromString(orientation + edge1 + edge2);
        // Since BPNET returns for instance H:W on one side and W:H on the other we have to check the reverse
        if (bt == BondType.UNKNOWN)
            bt = BondType.fromString(orientation + edge2 + edge1);
        return bt;
    }

    /**
     * Converts a single‑character edge code from bpnet format to internal format.
     * <p>
     * Mapping rules:
     * <ul>
     *   <li>{@code W}, {@code H}, {@code S} (case‑insensitive) → uppercase same letter</li>
     *   <li>{@code +} → {@code W}</li>
     *   <li>{@code z} → {@code S}</li>
     *   <li>{@code g} → {@code H}</li>
     *   <li>any other → {@code ?}</li>
     * </ul>
     *
     * @param edge a single character edge code (e.g., "W", "z", "+")
     * @return the converted edge letter for internal bond representation
     */
    private String convertEdge(String edge) {
        if (edge.toLowerCase().matches("[whs]")) return edge.toUpperCase();
        return switch (edge) {
            case "+" -> "W";
            case "z" -> "S";
            case "g" -> "H";
            default -> "?";
        };
    }
}