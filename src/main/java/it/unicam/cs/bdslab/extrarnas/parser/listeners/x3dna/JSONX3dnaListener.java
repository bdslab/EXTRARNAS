package it.unicam.cs.bdslab.extrarnas.parser.listeners.x3dna;

import it.unicam.cs.bdslab.extrarnas.parser.listeners.JSON.JSONBaseListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.JSON.JSONParser;
import it.unicam.cs.bdslab.extrarnas.parser.models.AuthorPair;
import it.unicam.cs.bdslab.extrarnas.parser.models.BondType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Parses the DSSR pairs array, retaining the author residue identifiers. */
public class JSONX3dnaListener extends JSONBaseListener {
    private static final Pattern RESIDUE = Pattern.compile(
            "^(?:[A-Za-z0-9]+/|[A-Za-z]+|[A-Za-z0-9]{3})(-?[0-9]+)(?:\\^([^\\s]))?$");
    private final List<AuthorPair> pairs = new ArrayList<>();

    @Override
    public void exitJson(JSONParser.JsonContext ctx) {
        var root = ctx.value().object();
        if (root == null) return;
        for (var member : root.member()) {
            if (member.STRING().getText().equals("\"pairs\"") && member.value().array() != null) {
                for (var value : member.value().array().value()) {
                    pairs.add(readPair(value.object()));
                }
            }
        }
    }

    public List<AuthorPair> getPairs() {
        return List.copyOf(pairs);
    }

    private AuthorPair readPair(JSONParser.ObjectContext pair) {
        if (pair == null) throw new IllegalArgumentException("Invalid DSSR pair");
        AuthorPair.Residue first = null;
        AuthorPair.Residue second = null;
        BondType type = BondType.UNKNOWN;
        for (var member : pair.member()) {
            switch (member.STRING().getText()) {
                case "\"nt1\"" -> first = readResidue(member);
                case "\"nt2\"" -> second = readResidue(member);
                case "\"LW\"" -> type = BondType.fromString(stringValue(member));
            }
        }
        if (first == null || second == null) {
            throw new IllegalArgumentException("Missing nt1 or nt2 in DSSR pair at line " + pair.getStart().getLine());
        }
        return new AuthorPair(first, second, type);
    }

    private AuthorPair.Residue readResidue(JSONParser.MemberContext member) {
        String identifier = stringValue(member);
        var parts = identifier.split("\\.");
        String residue = parts.length > 1 ? parts[1] : identifier;
        var match = RESIDUE.matcher(residue);
        if (!match.matches()) throw new IllegalArgumentException("Invalid DSSR residue: " + identifier);
        return new AuthorPair.Residue(Integer.parseInt(match.group(1)), match.group(2), residue.substring(0, 1),
                "line " + member.getStart().getLine() + ", residue " + identifier);
    }

    private String stringValue(JSONParser.MemberContext member) {
        var token = member.value().STRING();
        if (token == null) return "";
        String text = token.getText();
        return text.substring(1, text.length() - 1);
    }
}
