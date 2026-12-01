package it.unicam.cs.bdslab.extrarnas.parser.models;

/** An annotated pair whose endpoints still use the residue identifiers from the input structure. */
public record AuthorPair(Residue first, Residue second, BondType type) {
    public record Residue(int number, String insertion, String nucleotide, String location) {
    }
}
