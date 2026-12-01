package it.unicam.cs.bdslab.extrarnas.parser.listeners.fred;

import it.unicam.cs.bdslab.extrarnas.parser.models.BondType;
import it.unicam.cs.bdslab.extrarnas.parser.models.ExtendedRNASecondaryStructure;
import it.unicam.cs.bdslab.extrarnas.parser.models.Pair;

import java.util.function.ToIntBiFunction;

public final class Fr3dTextListener extends Fr3dTextGrammarBaseListener {
    private final ExtendedRNASecondaryStructure.Builder structure;
    private final ToIntBiFunction<Integer, String> residueMapping;

    public Fr3dTextListener(String sequence, ToIntBiFunction<Integer, String> residueMapping) {
        this.structure = new ExtendedRNASecondaryStructure.Builder().setSequence(sequence);
        this.residueMapping = residueMapping;
    }

    @Override
    public void exitInteraction(Fr3dTextGrammarParser.InteractionContext ctx) {
        String interaction = ctx.kind.getText();
        // Match the EBI writer's exclusions for near pairs and base-backbone contacts.
        if (interaction.contains("n") || interaction.contains("cWB") || interaction.contains("cBW")) {
            return;
        }
        int first = remap(ctx.left);
        int second = remap(ctx.right);
        // FR3D writes both directions of each interaction.
        if (first < second) {
            var type = BondType.fromString(interaction.replace("a", "").replace("b", ""));
            structure.addPair(new Pair(first, second, ctx.left.base.getText(), ctx.right.base.getText(), type));
        }
    }

    public ExtendedRNASecondaryStructure getStructure() {
        return structure.build();
    }

    private int remap(Fr3dTextGrammarParser.UnitContext unit) {
        String insertion = unit.insertion == null ? "" : unit.insertion.getText();
        try {
            return residueMapping.applyAsInt(Integer.parseInt(unit.number.getText()), insertion);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("line " + unit.getStart().getLine()
                    + ", unit " + unit.getText() + ": " + e.getMessage(), e);
        }
    }
}
