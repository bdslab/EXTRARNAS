grammar Fr3dTextGrammar;

fr3dFile : (interaction? NEWLINE)* interaction? EOF ;
interaction : left=unit TAB kind=field TAB right=unit TAB INTEGER ;

// Unit IDs omit trailing empty fields: atom, alternate location, insertion code, symmetry.
unit : field PIPE INTEGER PIPE field? PIPE base=field PIPE number=INTEGER
       (PIPE field? (PIPE field? (PIPE insertion=field? (PIPE field?)?)?)?)? ;

field : INTEGER | TEXT ;

PIPE : '|' ;
TAB : '\t' ;
NEWLINE : '\r'? '\n' ;
INTEGER : '-'? [0-9]+ ;
TEXT : ~[| \t\r\n]+ ;
SPACE : ' '+ -> skip ;
