/**
 * ANTLR 4 grammar for bpnet output files.
 *
 * This parser defines the grammar rules used to parse bpnet output files.
 * The input typically consists of lines representing nucleotide pairs with
 * their positions, annotations, and bonding information.
 *
 * @author Francesco Palozzi
 */
grammar BpnetGrammar;


// ------------------------------------
// Parser rules
// ------------------------------------

bpnetFile: pairs+ EOF;                    // One or more pair blocks

pairs: residue pair*;                    // Row residue and any interaction partners

pair: residue BOND;

residue: serial=INT number=authorNumber nucleotide=(TEXT | INT)
         insertion=('?' | TEXT | INT) chain=(TEXT | INT | '?');

authorNumber: '-'? INT;


// ------------------------------------
// Lexer rules
// ------------------------------------

PAIR_TYPE: ('BP' | 'TP' | 'BF') -> skip;  // Ignored (already captured as TEXT)
DEFORMATION: [0-9]'.'INT+ -> skip;        // Ignored numeric deformation values

INT: [0] | [1-9][0-9]*;                   // Non‑negative integer
TEXT: [A-Za-z0-9]+;                       // Alphanumeric string
BOND: EDGE ':' EDGE [CT];                 // e.g., W:WC (edge:edge + cis/trans)

WS: [ \t\r\n] -> skip;                    // Skip whitespace
COMMENT: '#' ~[\r\n]* -> skip;            // Skip # comments


// ------------------------------------
// Fragments
// ------------------------------------

fragment EDGE: [WHSwhszg+];               // Valid edge characters