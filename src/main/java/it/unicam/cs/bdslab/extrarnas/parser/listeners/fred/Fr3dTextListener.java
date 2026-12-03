package it.unicam.cs.bdslab.extrarnas.parser.listeners.fred;

import it.unicam.cs.bdslab.extrarnas.parser.models.AuthorPair;
import it.unicam.cs.bdslab.extrarnas.parser.models.BondType;

import java.util.ArrayList;
import java.util.List;

public final class Fr3dTextListener extends Fr3dTextGrammarBaseListener {
    private final List<AuthorPair> pairs = new ArrayList<>();

    @Override
    public void exitInteraction(Fr3dTextGrammarParser.InteractionContext ctx) {
        String interaction = ctx.kind.getText();
        // Match the EBI writer's exclusions for near pairs and base-backbone contacts.
        if (interaction.contains("n") || interaction.contains("cWB") || interaction.contains("cBW")) {
            return;
        }
        var type = BondType.fromString(interaction.replace("a", "").replace("b", ""));
        pairs.add(new AuthorPair(readResidue(ctx.left), readResidue(ctx.right), type));
    }

    public List<AuthorPair> getPairs() {
        return List.copyOf(pairs);
    }

    private AuthorPair.Residue readResidue(Fr3dTextGrammarParser.UnitContext unit) {
        String insertion = unit.insertion == null ? "" : unit.insertion.getText();
        String location = "line " + unit.getStart().getLine() + ", unit " + unit.getText();
        try {
            return new AuthorPair.Residue(Integer.parseInt(unit.number.getText()),
                    insertion, unit.base.getText(), location);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(location + ": " + e.getMessage(), e);
        }
    }
}
