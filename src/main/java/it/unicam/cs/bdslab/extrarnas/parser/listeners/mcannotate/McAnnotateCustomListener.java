package it.unicam.cs.bdslab.extrarnas.parser.listeners.mcannotate;

import it.unicam.cs.bdslab.extrarnas.parser.models.AuthorPair;
import it.unicam.cs.bdslab.extrarnas.parser.models.BondType;
import it.unicam.cs.bdslab.extrarnas.parser.models.ExtendedRNASecondaryStructure;
import it.unicam.cs.bdslab.extrarnas.parser.models.Pair;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses MC-Annotate base pairs and non-adjacent stackings using PDB residue identifiers.
 *
 * @author Francesco Palozzi
 */
public class McAnnotateCustomListener extends McAnnotateGrammarBaseListener {
    private final Map<String, Residue> residues = new HashMap<>();
    private final List<AuthorPair> pairs = new ArrayList<>();
    private final StringBuilder sequence = new StringBuilder();

    public List<AuthorPair> getPairs() {
        return List.copyOf(pairs);
    }

    /** Returns the structure indexed by MC-Annotate's residue list. */
    public ExtendedRNASecondaryStructure getStructure() {
        var builder = new ExtendedRNASecondaryStructure.Builder().setSequence(sequence.toString());
        for (AuthorPair pair : pairs) {
            var first = residues.get(pair.first().location());
            var second = residues.get(pair.second().location());
            builder.addPair(new Pair(first.index(), second.index(), pair.first().nucleotide(),
                    pair.second().nucleotide(), pair.type()));
        }
        return builder.build();
    }

    @Override
    public void enterResidueLine(McAnnotateGrammarParser.ResidueLineContext ctx) {
        String id = ctx.residue.getText();
        int numberStart = id.startsWith("'") ? id.indexOf('\'', 1) + 1 : 1;
        String[] parts = id.substring(numberStart).split("\\.", 2);
        String nucleotide = ctx.nucleotide.getText().substring(0, 1);
        String insertion = parts.length == 2 ? parts[1] : "";
        var author = new AuthorPair.Residue(Integer.parseInt(parts[0]), insertion, nucleotide, id);
        residues.put(id, new Residue(sequence.length(), author));
        sequence.append(nucleotide);
    }

    @Override
    public void enterNonAdjacentLine(McAnnotateGrammarParser.NonAdjacentLineContext ctx) {
        addPair(ctx.residuePair(), BondType.STACKING);
    }

    @Override
    public void enterBasePairLine(McAnnotateGrammarParser.BasePairLineContext ctx) {
        String bondText = ctx.BOND().getFirst().getText();
        TerminalNode orientation = ctx.ORIENTATION().stream()
                .filter(token -> token.getText().equals("cis") || token.getText().equals("trans"))
                .findFirst().orElse(null);
        addPair(ctx.residuePair(), getBondType(orientation, bondText));
    }

    /**
     * Converts an orientation and bond string into an internal {@link BondType}.
     * <p>
     * The bond format is {@code edge1/edge2} (e.g., "W/W"). Orientation is either
     * "cis" (converted to 'c') or "trans" (converted to 't').
     *
     * @param orientation the orientation token (may be null)
     * @param bond        the bond string (e.g., "W/W")
     * @return the corresponding {@code BondType}, or {@link BondType#UNKNOWN} if orientation is missing
     */
    private BondType getBondType(TerminalNode orientation, String bond) {
        if (orientation == null || orientation.getText().isEmpty()) return BondType.UNKNOWN;
        if (bond == null) return BondType.UNKNOWN;
        String o = orientation.getText().equals("cis") ? "c" : "t";
        String[] edges = bond.split("/");
        if (edges.length < 2 || edges[0].isEmpty() || edges[1].isEmpty()) return BondType.UNKNOWN;
        return BondType.fromString(o + edges[0].charAt(0) + edges[1].charAt(0));
    }

    private void addPair(McAnnotateGrammarParser.ResiduePairContext ctx, BondType type) {
        var first = residues.get(ctx.first.getText());
        var second = residues.get(ctx.second.getText());
        if (first != null && second != null) {
            pairs.add(new AuthorPair(first.author(), second.author(), type));
        }
    }

    private record Residue(int index, AuthorPair.Residue author) {
    }
}
