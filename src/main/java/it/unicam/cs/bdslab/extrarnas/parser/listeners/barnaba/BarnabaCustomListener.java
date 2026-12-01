package it.unicam.cs.bdslab.extrarnas.parser.listeners.barnaba;

import it.unicam.cs.bdslab.extrarnas.parser.models.BondType;
import it.unicam.cs.bdslab.extrarnas.parser.models.ExtendedRNASecondaryStructure;
import it.unicam.cs.bdslab.extrarnas.parser.models.Pair;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Keeps the PDB residue numbers reported by Barnaba until export resolves them. */
public class BarnabaCustomListener extends BarnabaGrammarBaseListener {

    private static final Pattern SEQUENCE_RESIDUE = Pattern.compile("([^_]+)_-?[0-9]+_[0-9]+(?:-|$)");

    private final ExtendedRNASecondaryStructure.Builder structureBuilder = new ExtendedRNASecondaryStructure.Builder();
    private final Map<Integer, PdbResidue> residueMap = new HashMap<>();

    public ExtendedRNASecondaryStructure getStructure() {
        return structureBuilder.build();
    }

    public Map<Integer, PdbResidue> getResidueMap() {
        return Map.copyOf(residueMap);
    }

    @Override
    public void exitInteractionLine(BarnabaGrammarParser.InteractionLineContext ctx) {
        var first = ctx.residueSpec(0);
        var second = ctx.residueSpec(1);
        structureBuilder.addPair(new Pair(
                Integer.parseInt(first.INT(0).getText()),
                Integer.parseInt(second.INT(0).getText()),
                first.NUCLEOTIDE().getText(),
                second.NUCLEOTIDE().getText(),
                getBondType(ctx.ANNOTATION().getText())));
    }

    private BondType getBondType(String annotation) {
        if (annotation.matches("[<>][<>]")) {
            return BondType.fromString("stacking");
        }
        String edges = switch (annotation.substring(0, 2)) {
            case "WC", "GU" -> "WW";
            default -> annotation.substring(0, 2);
        };
        return BondType.fromString(annotation.charAt(2) + edges);
    }

    @Override
    public void enterCommentLine(BarnabaGrammarParser.CommentLineContext ctx) {
        String comment = ctx.COMMENT().getText().substring(1).trim();
        if (comment.startsWith("residue-map ")) {
            String[] fields = comment.split("\\s+");
            residueMap.put(Integer.parseInt(fields[1]),
                    new PdbResidue(Integer.parseInt(fields[2]), fields.length > 3 ? fields[3] : ""));
        } else if (comment.startsWith("sequence ")) {
            var matcher = SEQUENCE_RESIDUE.matcher(comment.substring("sequence ".length()));
            StringBuilder sequence = new StringBuilder();
            while (matcher.find()) {
                sequence.append(matcher.group(1));
            }
            structureBuilder.setSequence(sequence.toString());
        } else if (comment.startsWith("PDB ")) {
            structureBuilder.addHeaderInfo("File name", comment.substring("PDB ".length()));
        }
    }

    public record PdbResidue(int number, String insertion) {
    }
}
