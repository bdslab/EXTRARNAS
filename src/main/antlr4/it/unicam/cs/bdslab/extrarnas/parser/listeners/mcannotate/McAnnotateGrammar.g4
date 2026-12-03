/*
 * Combined grammar for mc-annotate output files.
 *
 * Parses sections: Residue conformations, Adjacent stackings,
 * Non-Adjacent stackings, and Base-pairs, including summary counts.
 *
 * @author Francesco Palozzi
 */
grammar McAnnotateGrammar;

// ------------------------------------------------
// Parser rules
// ------------------------------------------------

mcAnnotateFile
    : residueSection
      adjacentSection
      nonAdjacentSection
      countSection
      basePairsSection
      EOF
    ;                                         // File structure: all sections in order

residueSection
    : RESIDUE_HEADER residueLine*
    ;                                     // Header followed by zero or more residue lines

adjacentSection
    : ADJACENT_HEADER adjacentLine*
    ;                                         // Adjacent stacking section

nonAdjacentSection
    : NON_ADJ_HEADER nonAdjacentLine*
    ;                                         // Non-adjacent stacking section

countSection
    : countLine+
    ;                                         // One or more count summary lines

basePairsSection
    : BASE_PAIRS_HEADER basePairLine*
    ;                                         // Base-pairs section

residueLine
    : residue=RESIDUE_ID COLON nucleotide=(IDENTIFIER | RESIDUE_ID) SUGAR? ANTI_SYN?
    ;                               // es. C1 : A C3p_endo anti   /   '3'1 : U C2p_endo anti

adjacentLine
    : residuePair COLON ADJACENT_5P DIRECTION PAIRING?
    ;                                         // es. C1-C2 : adjacent_5p upward

nonAdjacentLine
    : residuePair COLON DIRECTION (PAIRING ORIENTATION*)?
    ;                                         // es. C37-C104 : inward   /   '3'24-'3'56 : inward pairing

basePairLine
    : residuePair COLON NUCLEOTIDE_PAIR BOND+
      ( ADJACENT_5P | DIRECTION | PAIRING | ORIENTATION | ADDITIONAL | SAENGER | INT)*
    ;                                       // es. '3'2-'3'118 : G-C Ww/Ws pairing antiparallel cis one_hbond 130


residuePair
    : first=RESIDUE_ID '-' second=RESIDUE_ID
    ;

countLine
    : COUNT_STACKINGS
    | COUNT_ADJ
    | COUNT_NON_ADJ
    ;                                         // One of three count types


// ------------------------------------------------
// Lexer rules
// ------------------------------------------------

WS          : [ \t\r\n]+ -> skip ;            // Skip whitespace

// Section headers (dashed lines)
fragment DASH : '-' ;
RESIDUE_HEADER    : 'Residue conformations' WS* DASH+ ;
ADJACENT_HEADER   : 'Adjacent stackings' WS* DASH+ ;
NON_ADJ_HEADER    : 'Non-Adjacent stackings' WS* DASH+ ;
BASE_PAIRS_HEADER : 'Base-pairs' WS* DASH+ ;


// Count summary lines
COUNT_STACKINGS : 'Number of stackings =' WS* INT ;
COUNT_ADJ       : 'Number of adjacent stackings =' WS* INT ;
COUNT_NON_ADJ   : 'Number of non adjacent stackings =' WS* INT ;

// token keyword atomici (dichiarati PRIMA di IDENTIFIER/ADDITIONAL per vincere sui pareggi)
ADJACENT_5P : 'adjacent_5p' ;
DIRECTION   : 'outward' | 'downward' | 'inward' | 'upward' ;
PAIRING     : 'pairing' ;
ORIENTATION : 'antiparallel' | 'parallel' | 'cis' | 'trans' ;
ANTI_SYN    : 'anti' | 'syn' ;
SAENGER: [XVI]+;                              // Saenger classification (e.g., XI, VI)
SUGAR       : [a-zA-Z0-9_]+? ( 'endo' | 'exo' ) ;  // Sugar pucker (e.g., C3p_endo)
RESIDUE_ID
    : ('\'' [A-Za-z0-9]+ '\'' | [A-Za-z]) '-'? [0-9]+ ('.' [A-Za-z0-9])?
    ;

INT             : [0-9]+ ;

IDENTIFIER
    : [A-Za-z] [A-Za-z0-9]*                    // nucleotide (A, U, G, C)
    | [0-9] [A-Za-z0-9]*                       // nucleotide (2MG, 5MC...)
    ;

COLON           : ':' ;
NUCLEOTIDE_PAIR : [ACGU] '-' [ACGU] ;
BOND            : [a-zA-Z0-9'/]+ '/' [a-zA-Z0-9'/]+ ;  // W/W, O2'/Ww, Hh/O2', ...
ADDITIONAL      : [a-zA-Z0-9_]+ ;             // antiparallel, parallel, one_hbond, 130, ...
