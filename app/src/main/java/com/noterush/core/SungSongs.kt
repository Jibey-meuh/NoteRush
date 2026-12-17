package com.noterush.core

/**
 * Chansons du domaine public avec paroles, écrites en code simple (voir [SimpleCode]).
 * Elles sont ajoutées à la bibliothèque commune et se jouent à la voix comme à la flûte.
 */
object SungSongs {
    private val CODES = listOf(
        "au-clair" to """
            # Au clair de la lune
            # 100 BPM
            C4/Au C4/clair C4/de D4/la | E4:2/lu- D4:2/ne | C4/mon E4/a- D4/mi D4/Pier- | C4:4/rot |
            C4/Prê- C4/te- C4/moi D4/ta | E4:2/plu- D4:2/me | C4/pour E4/é- D4/crire D4/un | C4:4/mot |
            D4/Ma D4/chan- D4/delle D4/est | A3:2/mor- A3:2/te | D4/je C4/n'ai B3/plus A3/de | G3:4/feu |
            C4/Ou- C4/vre- C4/moi D4/ta | E4:2/por- D4:2/te | C4/pour E4/l'a- D4/mour D4/de | C4:4/Dieu |
        """,
        "frere-jacques" to """
            # Frère Jacques
            # 100 BPM
            C4/Frè- D4/re E4/Jac- C4/ques | C4/Frè- D4/re E4/Jac- C4/ques |
            E4/Dor- F4/mez G4:2/vous | E4/Dor- F4/mez G4:2/vous |
            G4:0.5/Son- A4:0.5/nez G4:0.5/les F4:0.5/ma- E4/ti- C4/nes | G4:0.5/Son- A4:0.5/nez G4:0.5/les F4:0.5/ma- E4/ti- C4/nes |
            C4/Ding G3/dang C4:2/dong | C4/Ding G3/dang C4:2/dong |
        """,
        "ah-vous-dirai-je" to """
            # Ah ! vous dirai-je, maman
            # 100 BPM
            C4/Ah C4/vous G4/di- G4/rai- | A4/je A4/ma- G4:2/man |
            F4/ce F4/qui E4/cau- E4/se | D4/mon D4/tour- C4:2/ment |
            G4/Pa- G4/pa F4/veut F4/que | E4/je E4/rai- D4:2/sonne |
            G4/Com- G4/m'u- F4/ne F4/gran- | E4/de E4/per- D4:2/sonne |
            C4/Moi C4/je G4/dis G4/que | A4/les A4/bon- G4:2/bons |
            F4/va- F4/lent E4/mieux E4/que | D4/la D4/rai- C4:2/son |
        """,
    )

    val all: List<Sheet> by lazy {
        CODES.map { (id, code) -> SimpleCode.parse(code.trimIndent(), id = "builtin-$id", origin = SheetOrigin.BUILT_IN) }
    }
}
