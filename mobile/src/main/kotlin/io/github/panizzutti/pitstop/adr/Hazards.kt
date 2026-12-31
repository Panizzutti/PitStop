package io.github.panizzutti.pitstop.adr

import io.github.panizzutti.pitstop.i18n.Language

/**
 * Short public-facing explanations, not incident instructions. No plate predicts a truck's
 * condition.
 */
private val riskNames =
    mapOf(
        "1" to Terms("Explosive", "Esplosivo", "Explosif", "Explosiv"),
        "1.1" to
            Terms(
                "Mass explosion",
                "Esplosione in massa",
                "Explosion en masse",
                "Massenexplosion",
            ),
        "1.2" to
            Terms(
                "Explosive · fragments",
                "Esplosivo · proiezioni",
                "Explosif · projections",
                "Explosiv · Splitterflug",
            ),
        "1.3" to
            Terms(
                "Explosive · fire",
                "Esplosivo · incendio",
                "Explosif · incendie",
                "Explosiv · Brandgefahr",
            ),
        "1.4" to
            Terms(
                "Explosive · local effects",
                "Esplosivo · effetti locali",
                "Explosif · effets locaux",
                "Explosiv · örtliche Wirkung",
            ),
        "1.5" to
            Terms(
                "Mass explosion",
                "Esplosione in massa",
                "Explosion en masse",
                "Massenexplosion",
            ),
        "1.6" to
            Terms(
                "Explosive article",
                "Oggetto esplosivo",
                "Objet explosif",
                "Explosiver Gegenstand",
            ),
        "2" to Terms("Gas", "Gas", "Gaz", "Gas"),
        "2.1" to Terms("Flammable gas", "Gas infiammabile", "Gaz inflammable", "Entzündbares Gas"),
        "2.2" to
            Terms(
                "Non-flammable gas",
                "Gas non infiammabile",
                "Gaz non inflammable",
                "Nicht entzündbares Gas",
            ),
        "2.3" to Terms("Toxic gas", "Gas tossico", "Gaz toxique", "Giftiges Gas"),
        "3" to
            Terms(
                "Flammable liquid",
                "Liquido infiammabile",
                "Liquide inflammable",
                "Entzündbare Flüssigkeit",
            ),
        "4.1" to
            Terms(
                "Flammable solid or reactive material",
                "Solido infiammabile o materia reattiva",
                "Solide inflammable ou matière réactive",
                "Entzündbarer Feststoff oder reaktiver Stoff",
            ),
        "4.2" to
            Terms(
                "Spontaneous ignition",
                "Accensione spontanea",
                "Inflammation spontanée",
                "Selbstentzündung",
            ),
        "4.3" to
            Terms(
                "Water-reactive",
                "Reattivo con acqua",
                "Réagit avec l’eau",
                "Reagiert mit Wasser",
            ),
        "5.1" to Terms("Oxidiser", "Comburente", "Comburant", "Brandfördernd"),
        "5.2" to
            Terms(
                "Organic peroxide",
                "Perossido organico",
                "Peroxyde organique",
                "Organisches Peroxid",
            ),
        "6.1" to Terms("Toxic", "Tossico", "Toxique", "Giftig"),
        "6.2" to Terms("Infectious", "Infettivo", "Infectieux", "Ansteckungsgefährlich"),
        "7" to Terms("Radioactive", "Radioattivo", "Radioactif", "Radioaktiv"),
        "8" to Terms("Corrosive", "Corrosivo", "Corrosif", "Ätzend"),
        "9" to Terms("Other hazards", "Altri pericoli", "Autres dangers", "Sonstige Gefahren"),
    )

fun riskName(label: String, italian: Boolean): String = riskName(label, Language.legacy(italian))

fun riskName(label: String, language: Language): String = riskNames.getValue(label)(language)

private val effects =
    mapOf(
        "1" to
            Terms(
                "Blast, heat and flying fragments are possible.",
                "Sono possibili onde d’urto, calore e proiezioni di frammenti.",
                "Une onde de choc, de la chaleur et des projections de fragments sont possibles.",
                "Druckwellen, Hitze und umherfliegende Splitter sind möglich.",
            ),
        "1.1" to
            Terms(
                "The entire load can be involved in an explosion.",
                "Un’esplosione può coinvolgere tutto il carico.",
                "Une explosion peut toucher tout le chargement.",
                "Eine Explosion kann die gesamte Ladung erfassen.",
            ),
        "1.2" to
            Terms(
                "An explosion can throw dangerous fragments.",
                "L’esplosione può proiettare frammenti pericolosi.",
                "Une explosion peut projeter des fragments dangereux.",
                "Eine Explosion kann gefährliche Splitter umherschleudern.",
            ),
        "1.3" to
            Terms(
                "Fire, intense heat and smaller blasts or fragments are possible.",
                "Possibili incendio, calore intenso e scoppi o proiezioni locali.",
                "Un incendie, une chaleur intense et de petites explosions ou des projections sont possibles.",
                "Brände, starke Hitze, kleinere Explosionen oder Splitterflug sind möglich.",
            ),
        "1.4" to
            Terms(
                "There is an explosion hazard, usually limited to the package.",
                "Esiste un rischio di scoppio, in genere circoscritto all’imballaggio.",
                "Le risque d’explosion se limite en général au colis.",
                "Die Explosionsgefahr ist meist auf das einzelne Versandstück begrenzt.",
            ),
        "1.5" to
            Terms(
                "Very insensitive material, still capable of a mass explosion.",
                "Materia molto poco sensibile, con rischio di esplosione in massa.",
                "La matière est très peu sensible, mais une explosion en masse reste possible.",
                "Der Stoff ist sehr unempfindlich. Eine Massenexplosion ist dennoch möglich.",
            ),
        "1.6" to
            Terms(
                "Extremely insensitive articles. Individual items can still explode.",
                "Oggetti estremamente poco sensibili. Singoli elementi possono esplodere.",
                "Ces objets sont extrêmement peu sensibles. Un objet isolé peut néanmoins exploser.",
                "Die Gegenstände sind extrem unempfindlich. Einzelne Stücke können dennoch explodieren.",
            ),
        "2" to
            Terms(
                "A release can make the surrounding air unsafe to breathe.",
                "Una fuga può rendere l’aria pericolosa da respirare.",
                "En cas de fuite, l’air ambiant peut devenir dangereux à respirer.",
                "Tritt Gas aus, kann das Einatmen der Luft gefährlich sein.",
            ),
        "2.1" to
            Terms(
                "A gas leak can ignite and cause serious burns.",
                "Una fuga di gas può incendiarsi e causare ustioni gravi.",
                "Le gaz qui s’échappe peut s’enflammer et causer de graves brûlures.",
                "Austretendes Gas kann sich entzünden und schwere Verbrennungen verursachen.",
            ),
        "2.2" to
            Terms(
                "A gas release can displace oxygen and cause suffocation.",
                "Una fuoriuscita può ridurre l’ossigeno e causare asfissia.",
                "Le gaz qui s’échappe peut chasser l’oxygène et provoquer une asphyxie.",
                "Austretendes Gas kann Sauerstoff verdrängen und zum Ersticken führen.",
            ),
        "2.3" to
            Terms(
                "Inhaling the gas can cause severe poisoning.",
                "Respirare il gas può provocare gravi intossicazioni.",
                "L’inhalation du gaz peut provoquer une intoxication grave.",
                "Das Einatmen des Gases kann zu schweren Vergiftungen führen.",
            ),
        "3" to
            Terms(
                "Spilled liquid or its vapours can catch fire.",
                "Il liquido disperso o i suoi vapori possono incendiarsi.",
                "Le liquide répandu ou ses vapeurs peuvent s’enflammer.",
                "Ausgelaufene Flüssigkeit oder ihre Dämpfe können sich entzünden.",
            ),
        "4.1" to
            Terms(
                "The material can ignite or decompose with intense heat release.",
                "La materia può incendiarsi o decomporsi liberando calore intenso.",
                "La matière peut s’enflammer ou se décomposer en dégageant beaucoup de chaleur.",
                "Der Stoff kann sich entzünden oder unter starker Wärmeentwicklung zersetzen.",
            ),
        "4.2" to
            Terms(
                "The material can heat up and catch fire on its own.",
                "La materia può scaldarsi e prendere fuoco spontaneamente.",
                "La matière peut chauffer et s’enflammer spontanément.",
                "Der Stoff kann sich von selbst erwärmen und entzünden.",
            ),
        "4.3" to
            Terms(
                "Contact with water can release flammable gases.",
                "A contatto con l’acqua può liberare gas infiammabili.",
                "Le contact avec l’eau peut libérer des gaz inflammables.",
                "Bei Kontakt mit Wasser können entzündbare Gase entstehen.",
            ),
        "5.1" to
            Terms(
                "It can start a fire or make it burn more fiercely.",
                "Può innescare o intensificare un incendio.",
                "La matière peut déclencher ou aggraver un incendie.",
                "Der Stoff kann einen Brand auslösen oder verstärken.",
            ),
        "5.2" to
            Terms(
                "It can decompose violently and release heat and gases.",
                "Può decomporsi violentemente liberando calore e gas.",
                "La matière peut se décomposer violemment en dégageant de la chaleur et des gaz.",
                "Der Stoff kann sich heftig zersetzen und dabei Wärme und Gase freisetzen.",
            ),
        "6.1" to
            Terms(
                "Exposure can cause serious poisoning.",
                "L’esposizione può causare gravi intossicazioni.",
                "L’exposition peut provoquer une intoxication grave.",
                "Der Stoff kann schwere Vergiftungen verursachen.",
            ),
        "6.2" to
            Terms(
                "Exposure can transmit disease to people or animals.",
                "L’esposizione può trasmettere malattie a persone o animali.",
                "L’exposition peut transmettre des maladies aux humains ou aux animaux.",
                "Krankheiten können auf Menschen oder Tiere übertragen werden.",
            ),
        "7" to
            Terms(
                "There may be a risk of radiation exposure or contamination.",
                "Possibile esposizione a radiazioni o contaminazione radioattiva.",
                "Une exposition aux rayonnements ou une contamination radioactive est possible.",
                "Eine Strahlenbelastung oder eine radioaktive Kontamination ist möglich.",
            ),
        "8" to
            Terms(
                "Contact can severely burn skin and eyes or damage metals.",
                "Il contatto può ustionare pelle e occhi o danneggiare i metalli.",
                "Le contact peut causer de graves brûlures de la peau et des yeux ou endommager les métaux.",
                "Bei Kontakt kann der Stoff Haut und Augen schwer verätzen oder Metalle angreifen.",
            ),
        "9" to
            Terms(
                "The risks depend on the material and how it is carried.",
                "I rischi dipendono dal materiale e dalle condizioni di trasporto.",
                "Les risques dépendent de la matière et des conditions de transport.",
                "Die Risiken hängen vom Stoff und von den Transportbedingungen ab.",
            ),
    )
private val batteryCodes =
    setOf(
        "3090",
        "3091",
        "3480",
        "3481",
        "3536",
        "3551",
        "3552",
        "3556",
        "3557",
        "3558",
        "3563",
        "3564",
    )
private val hotCodes = setOf("3256", "3257", "3258", "2304")
private val genericGas = setOf("1950", "2037")
private val dryCold =
    setOf("1003", "1038", "1073", "1951", "1963", "1966", "1972", "1977", "2186", "2187", "1845")
private val waterCodes =
    setOf(
        "323",
        "X323",
        "X362",
        "X382",
        "423",
        "X423",
        "X432",
        "462",
        "482",
        "X482",
        "623",
        "642",
        "823",
        "842",
    )

data class Report(
    val labels: List<String>,
    val risks: List<String>,
    val explosion: String,
    val uncertain: Boolean,
)

fun Good.report(hin: String, italian: Boolean): Report = report(hin, Language.legacy(italian))

fun Good.report(hin: String, language: Language): Report {
    require(accepts(hin))
    val labels = labels(hin)
    val uncertain = variants.count { hin.isBlank() || hin in it.hazards } > 1
    val gas = adrClass == "2"
    val hot = un in hotCodes || hin == "99" || hin == "44" || hin == "446"
    val releasesGasWithWater = "4.3" in labels
    val water = hin in waterCodes || releasesGasWithWater
    val points = buildList {
        when {
            un == "1203" ->
                add(
                    language(
                        "It evaporates easily and its vapours can catch fire.",
                        "Evapora facilmente e i vapori possono incendiarsi.",
                        "Elle s’évapore facilement et ses vapeurs peuvent s’enflammer.",
                        "Es verdunstet leicht. Seine Dämpfe können sich entzünden.",
                    )
                )
            un in genericGas ->
                add(
                    language(
                        "The contents are under pressure and may be flammable, toxic, corrosive or oxidising.",
                        "Il contenuto sotto pressione può essere infiammabile, tossico, corrosivo o comburente.",
                        "Le contenu sous pression peut être inflammable, toxique, corrosif ou comburant.",
                        "Der Inhalt steht unter Druck und kann entzündbar, giftig, ätzend oder brandfördernd sein.",
                    )
                )
            un in batteryCodes ->
                add(
                    language(
                        "Damaged batteries can overheat, catch fire and release hazardous fumes.",
                        "Le batterie danneggiate possono surriscaldarsi, incendiarsi e liberare fumi pericolosi.",
                        "Les piles et batteries endommagées peuvent surchauffer, s’enflammer et dégager des fumées dangereuses.",
                        "Beschädigte Batterien können überhitzen, Feuer fangen und gefährliche Dämpfe freisetzen.",
                    )
                )
            un == "3082" || un == "3077" ->
                add(
                    language(
                        "A spill can pollute soil and water and harm aquatic life.",
                        "Una dispersione può contaminare il suolo e l’acqua e danneggiare gli organismi acquatici.",
                        "En cas de déversement, le produit peut polluer les sols et l’eau et nuire à la vie aquatique.",
                        "Ausgetretener Stoff kann Böden und Gewässer verschmutzen und Wasserlebewesen schädigen.",
                    )
                )
            hot -> {
                add(
                    language(
                        "A spill can cause severe burns from the high temperature.",
                        "Una fuoriuscita può causare gravi ustioni per l’alta temperatura.",
                        "En cas de fuite, la chaleur du produit peut causer de graves brûlures.",
                        "Tritt der heiße Stoff aus, kann er schwere Verbrennungen verursachen.",
                    )
                )
                for (l in labels) if (l != "9") add(effects.getValue(l)(language))
            }
            un == "1845" ->
                add(
                    language(
                        "Extreme cold can injure skin. Carbon dioxide can displace oxygen.",
                        "Il freddo può ustionare la pelle. L’anidride carbonica può ridurre l’ossigeno.",
                        "Le froid extrême peut abîmer la peau. Le dioxyde de carbone peut chasser l’oxygène.",
                        "Extreme Kälte kann die Haut schädigen. Kohlendioxid kann Sauerstoff verdrängen.",
                    )
                )
            un == "2212" || un == "2590" ->
                add(
                    language(
                        "Airborne asbestos fibres can cause serious lung disease.",
                        "Le fibre di amianto disperse in aria possono provocare gravi malattie polmonari.",
                        "Les fibres d’amiante en suspension dans l’air peuvent causer de graves maladies pulmonaires.",
                        "Asbestfasern in der Luft können schwere Lungenerkrankungen verursachen.",
                    )
                )
            un in setOf("2315", "3151", "3152", "3432") ->
                add(
                    language(
                        "A leak can cause persistent environmental contamination.",
                        "Una perdita può contaminare l’ambiente a lungo.",
                        "Une fuite peut contaminer durablement l’environnement.",
                        "Bei einem Leck kann die Umwelt langfristig verunreinigt werden.",
                    )
                )
            un == "2211" || un == "3314" ->
                add(
                    language(
                        "The material can give off flammable vapours.",
                        "La materia può liberare vapori infiammabili.",
                        "La matière peut dégager des vapeurs inflammables.",
                        "Der Stoff kann entzündbare Dämpfe freisetzen.",
                    )
                )
            un == "3359" ->
                add(
                    language(
                        "Residual fumigant gas may be toxic.",
                        "I residui gassosi del trattamento possono essere tossici.",
                        "Les gaz qui subsistent après la fumigation peuvent être toxiques.",
                        "Gasreste nach der Begasung können giftig sein.",
                    )
                )
            un == "3166" ->
                add(
                    language(
                        "Fuel leaks or damage to the power system may start a fire.",
                        "Una perdita di carburante o danni all’alimentazione possono causare un incendio.",
                        "Une fuite de carburant ou des dégâts au système d’alimentation peuvent causer un incendie.",
                        "Austretender Kraftstoff oder Schäden an der Energieversorgung können einen Brand auslösen.",
                    )
                )
            un == "3171" ->
                add(
                    language(
                        "Damage to the power system may start a fire.",
                        "Danni al sistema di alimentazione possono causare un incendio.",
                        "Des dommages au système d’alimentation électrique peuvent provoquer un incendie.",
                        "Schäden an der Stromversorgung können einen Brand auslösen.",
                    )
                )
            un == "2900" ->
                add(
                    language(
                        "Infectious for animals. There is a risk of spreading disease.",
                        "Infettante per gli animali. Possibile diffusione di malattie.",
                        "Cette matière peut propager des maladies chez les animaux.",
                        "Der Stoff ist für Tiere ansteckend und kann Krankheiten verbreiten.",
                    )
                )
            else -> {
                for (l in labels) {
                    if (l == "4.3" && hin.startsWith("X")) continue
                    if (l == "2.2" && "5.1" in labels) continue
                    if (l == "2.2" && adrClass != "2") continue
                    add(effects.getValue(l)(language))
                }
            }
        }
        if (hin.startsWith("X") && releasesGasWithWater)
            add(
                0,
                language(
                    "The X warns that a reaction with water can release flammable gases.",
                    "La X segnala che il contatto con l’acqua può liberare gas infiammabili.",
                    "La lettre X indique que le contact avec l’eau peut dégager des gaz inflammables.",
                    "Das X warnt davor, dass bei Kontakt mit Wasser entzündbare Gase entstehen können.",
                ),
            )
        else if (hin.startsWith("X"))
            add(
                0,
                language(
                    "The X warns of a dangerous reaction with water.",
                    "La X segnala una reazione pericolosa con l’acqua.",
                    "La lettre X signale une réaction dangereuse avec l’eau.",
                    "Das X weist auf eine gefährliche Reaktion mit Wasser hin.",
                ),
            )
        else if (
            !releasesGasWithWater &&
                hin.isBlank() &&
                hazards.isNotEmpty() &&
                hazards.all { it.startsWith("X") }
        )
            add(
                language(
                    "A dangerous reaction with water is possible.",
                    "Può reagire pericolosamente con l’acqua.",
                    "Une réaction dangereuse avec l’eau est possible.",
                    "Eine gefährliche Reaktion mit Wasser ist möglich.",
                )
            )
        if (
            un != "1845" &&
                (un in dryCold ||
                    (if (hin.isBlank()) hazards.any { it.startsWith("22") }
                    else hin.startsWith("22")))
        )
            add(
                language(
                    "Extreme cold can cause frostbite.",
                    "Il freddo estremo può causare lesioni da congelamento.",
                    "Le froid extrême peut causer des gelures.",
                    "Extreme Kälte kann Erfrierungen verursachen.",
                )
            )
        if (
            guides.any { it in setOf(137, 139, 144, 155, 156, 157, 166) } &&
                !water &&
                !hin.startsWith("X") &&
                hazards.none { it.startsWith("X") }
        )
            add(
                language(
                    "Some products in this group react strongly with water.",
                    "Alcuni prodotti del gruppo reagiscono violentemente con l’acqua.",
                    "Certains produits de ce groupe réagissent violemment avec l’eau.",
                    "Einige Produkte dieser Gruppe reagieren heftig mit Wasser.",
                )
            )
    }
        .distinct()
    val blast =
        when {
            un == "1203" ->
                language(
                    "If vapours build up in an enclosed space, a spark can cause an explosion.",
                    "Se i vapori si accumulano in uno spazio chiuso, una scintilla può provocare un’esplosione.",
                    "Si les vapeurs s’accumulent dans un espace clos, une étincelle peut provoquer une explosion.",
                    "Sammeln sich die Dämpfe in einem geschlossenen Raum, kann ein Funke eine Explosion auslösen.",
                )
            adrClass == "1" ->
                when (labels.first()) {
                    "1.1",
                    "1.5" ->
                        language(
                            "Yes. This division has a mass explosion hazard.",
                            "Sì. Questa divisione presenta un rischio di esplosione in massa.",
                            "Oui. Cette division présente un risque d’explosion en masse.",
                            "Ja. Bei dieser Unterklasse besteht die Gefahr einer Massenexplosion.",
                        )
                    "1.2",
                    "1.3",
                    "1.4",
                    "1.6" ->
                        language(
                            "Yes. Local explosions are possible. This division is not classed for mass explosion.",
                            "Sì. Sono possibili esplosioni locali. La divisione non indica un rischio di esplosione in massa.",
                            "Oui. Des explosions locales sont possibles. Cette division n’indique pas de risque d’explosion en masse.",
                            "Ja. Örtlich begrenzte Explosionen sind möglich. Die Einstufung weist keine Gefahr einer Massenexplosion aus.",
                        )
                    else ->
                        language(
                            "Yes. This is an explosive material or article.",
                            "Sì. Si tratta di una materia o di un oggetto esplosivo.",
                            "Oui. Il s’agit d’une matière ou d’un objet explosif.",
                            "Ja. Es handelt sich um einen explosiven Stoff oder Gegenstand.",
                        )
                }
            un in batteryCodes || un == "3171" ->
                language(
                    "Overheating can rupture cells or release gases that may ignite.",
                    "Il surriscaldamento può rompere le celle o liberare gas che possono incendiarsi.",
                    "En cas de surchauffe, les cellules peuvent éclater ou libérer des gaz inflammables.",
                    "Bei Überhitzung können Batteriezellen platzen oder entzündbare Gase freisetzen.",
                )
            un in genericGas ->
                language(
                    "Heated containers may burst. Some contents can also ignite.",
                    "I recipienti riscaldati possono scoppiare. Alcuni contenuti possono anche incendiarsi.",
                    "La chaleur peut faire éclater les récipients. Selon sa nature, le contenu peut aussi s’enflammer.",
                    "Bei Hitze können Behälter bersten. In manchen Fällen kann sich auch der Inhalt entzünden.",
                )
            "2.1" in labels ->
                language(
                    "Escaped gas may form an explosive cloud. A heated container can burst.",
                    "Una fuga può formare una nube esplosiva. Un recipiente riscaldato può scoppiare.",
                    "Le gaz qui s’échappe peut former un nuage explosif. Un récipient chauffé peut éclater.",
                    "Austretendes Gas kann eine explosionsfähige Wolke bilden. Bei Hitze kann der Behälter bersten.",
                )
            // UN 3169 is explicitly a non-pressurised sample.
            gas && un != "3169" ->
                language(
                    "A pressurised container can burst if heated.",
                    "Un recipiente in pressione può scoppiare se riscaldato.",
                    "Un récipient sous pression peut éclater sous l’effet de la chaleur.",
                    "Ein Druckbehälter kann bei Hitze bersten.",
                )
            releasesGasWithWater ->
                language(
                    "The gases released can catch fire or explode.",
                    "I gas liberati possono incendiarsi o esplodere.",
                    "Les gaz dégagés peuvent s’enflammer ou exploser.",
                    "Die freigesetzten Gase können sich entzünden oder explodieren.",
                )
            water ->
                language(
                    "A reaction with water can release gas and lead to fire or explosion.",
                    "La reazione con acqua può liberare gas e provocare incendi o esplosioni.",
                    "La réaction avec l’eau peut libérer du gaz et provoquer un incendie ou une explosion.",
                    "Bei der Reaktion mit Wasser kann Gas frei werden und einen Brand oder eine Explosion auslösen.",
                )
            "1" in labels || 113 in guides ->
                language(
                    "Yes. Some materials in this group can regain explosive properties.",
                    "Sì. Alcune materie di questo gruppo possono riacquistare proprietà esplosive.",
                    "Oui. Certaines matières de ce groupe peuvent retrouver leurs propriétés explosives.",
                    "Ja. Manche Stoffe dieser Gruppe können ihre explosiven Eigenschaften wiedererlangen.",
                )
            "5.2" in labels || guides.any { it in setOf(143, 145, 146, 148, 149, 150) } ->
                language(
                    "Violent decomposition may cause fire or explosion.",
                    "Una decomposizione violenta può provocare un incendio o un’esplosione.",
                    "Une décomposition violente peut provoquer un incendie ou une explosion.",
                    "Eine heftige Zersetzung kann einen Brand oder eine Explosion auslösen.",
                )
            "5.1" in labels ->
                language(
                    "Violent reactions, including explosions, are possible.",
                    "Sono possibili reazioni violente, anche esplosive.",
                    "Des réactions violentes, voire des explosions, sont possibles.",
                    "Heftige Reaktionen bis hin zu Explosionen sind möglich.",
                )
            "3" in labels || un in setOf("2211", "3314", "3166") ->
                language(
                    "A build-up of flammable vapour may explode. Heated containers may burst.",
                    "Un accumulo di vapori infiammabili può esplodere. I recipienti riscaldati possono scoppiare.",
                    "Des vapeurs inflammables peuvent s’accumuler et exploser. Les récipients chauffés peuvent éclater.",
                    "Entzündbare Dämpfe können sich ansammeln und explodieren. Bei Hitze können Behälter bersten.",
                )
            guides.any { it == 170 } ->
                language(
                    "Fine metal dust can present a fire or explosion hazard.",
                    "Le polveri metalliche fini possono comportare un rischio di incendio o esplosione.",
                    "Les poussières métalliques fines peuvent présenter un risque d’incendie ou d’explosion.",
                    "Bei feinem Metallstaub besteht unter Umständen Brand- oder Explosionsgefahr.",
                )
            "4.1" in labels || "4.2" in labels ->
                language(
                    "Fire is a concern. Some materials in this group can also explode.",
                    "Il rischio principale è l’incendio. Alcune materie del gruppo possono anche esplodere.",
                    "Le risque principal est l’incendie. Certaines matières de ce groupe peuvent aussi exploser.",
                    "Die Hauptgefahr ist ein Brand. Einige Stoffe dieser Gruppe können auch explodieren.",
                )
            un == "1845" ->
                language(
                    "Gas can build up and burst a sealed container.",
                    "L’accumulo di gas può far scoppiare un contenitore chiuso.",
                    "Une accumulation de gaz peut faire éclater un récipient fermé hermétiquement.",
                    "Angesammeltes Gas kann einen dicht verschlossenen Behälter zum Bersten bringen.",
                )
            else -> unspecifiedExplosion(language)
        }
    return Report(labels, points, blast, uncertain)
}

private fun unspecifiedExplosion(language: Language) =
    language(
        "The number does not establish an explosion risk. A damaged or heated container can still be dangerous.",
        "Il numero non basta per valutare il rischio di esplosione. Un recipiente danneggiato o caldo può comunque essere pericoloso.",
        "Le numéro seul ne suffit pas à évaluer le risque d’explosion. Un récipient abîmé ou chauffé peut être dangereux.",
        "Die Nummer allein genügt nicht, um die Explosionsgefahr zu beurteilen. Erhitzte oder beschädigte Behälter können gefährlich sein.",
    )

fun Good.statusNote(italian: Boolean): String? = statusNote(Language.legacy(italian))

fun Good.statusNote(language: Language): String? {
    return when (status) {
        "ban" ->
            language(
                "Transport listed as prohibited in ADR 2025.",
                "Trasporto indicato come vietato nell’ADR 2025.",
                "Transport indiqué comme interdit par l’ADR 2025.",
                "Im ADR 2025 als nicht zur Beförderung zugelassen aufgeführt.",
            )
        "noadr" ->
            language(
                "Listed as outside the scope of ADR 2025.",
                "Voce indicata come non soggetta all’ADR 2025.",
                "Cette rubrique est indiquée comme non soumise à l’ADR 2025.",
                "Laut Eintrag unterliegt der Transport nicht dem ADR 2025.",
            )
        "old" ->
            language(
                "Historical ADR 2025 entry removed in the 2027 amendments.",
                "Voce storica ADR 2025 eliminata negli emendamenti 2027.",
                "Cette rubrique de l’ADR 2025 a été supprimée dans les amendements de 2027.",
                "Dieser Eintrag aus dem ADR 2025 entfällt mit den Änderungen von 2027.",
            )
        "new" ->
            language(
                "New entry in the 2027 amendments.",
                "Nuova voce degli emendamenti 2027.",
                "Nouvelle rubrique introduite par les amendements de 2027.",
                "Neuer Eintrag mit den Änderungen von 2027.",
            )
        "change" ->
            language(
                "2025 and 2027 entries differ. This card includes the additional hazards and plate combinations.",
                "La voce cambia tra il 2025 e il 2027. La scheda include anche i pericoli e le combinazioni aggiunti.",
                "La rubrique change entre 2025 et 2027. Cette fiche inclut les dangers et les combinaisons de codes ajoutés.",
                "Der Eintrag ändert sich von 2025 auf 2027. Die Karte enthält auch die zusätzlichen Gefahren und Nummernkombinationen.",
            )
        else -> null
    }
}

// Omit the "not otherwise specified" shorthand and duplicate fuel names only in speech.
private val unspecified =
    Regex(
        """,?\s+n\.\s*(?:o\.\s*s|a\.\s*[sg]|s\.\s*a)\.?(?=\s|[,.;)]|$)""",
        RegexOption.IGNORE_CASE,
    )
private val fuelAlias = Regex("""\s+\((?:gasoline|GPL|GNL|LPG|LNG|GNC|CNG)\)""")
private val refrigerant =
    Regex("""\bR[- ]?(C)?[- ]?(\d{2,4})([a-z]\d?)?\b""", RegexOption.IGNORE_CASE)
private val materialGroup = Regex("""\b(LSA|SCO)\s*-\s*(I{1,3})\b""", RegexOption.IGNORE_CASE)
private val packageType = Regex("""\bB\s*\(([UM])\)""", RegexOption.IGNORE_CASE)
private val oxidationState = Regex("""(?<=\p{L})\((I{1,3}|IV)\)""")
private val spokenUnit = Regex("""(?<=\d)\s*(%|°C\b|kPa\b|Wh\b)""", RegexOption.IGNORE_CASE)
private val initialism =
    Regex(
        """\b(?:HVO|GPL|GNL|GNC|LPG|LNG|CNG|ADR|PVC|TNT|HMX|RDX|PETN|NTO|PCBs?|LSA|SCO)\b""",
        RegexOption.IGNORE_CASE,
    )

private fun String.spokenTitle(): String =
    replace(unspecified, "")
        .replace(fuelAlias, "")
        .replace(refrigerant) {
            val (series, number, suffix) = it.destructured
            listOf("R", series.uppercase(), number, suffix.uppercase())
                .filter { part -> part.isNotEmpty() }
                .joinToString(" ")
        }
        .replace(materialGroup) {
            val (group, level) = it.destructured
            "$group ${level.length}"
        }
        .replace(packageType) { "B ${it.groupValues[1].uppercase()}" }
        .replace(oxidationState) {
            val numeral = it.groupValues[1]
            " ${if (numeral == "IV") 4 else numeral.length}"
        }
        .trimEnd(' ', '.')

private fun String.forSpeech(language: Language): String =
    replace(spokenUnit) {
            when (it.groupValues[1].lowercase()) {
                "%" -> language(" percent", " per cento", " pour cent", " Prozent")
                "°c" ->
                    language(
                        " degrees Celsius",
                        " gradi Celsius",
                        " degrés Celsius",
                        " Grad Celsius",
                    )
                "kpa" -> language(" kilopascals", " chilopascal", " kilopascals", " Kilopascal")
                "wh" -> language(" watt hours", " wattora", " wattheures", " Wattstunden")
                else -> it.value
            }
        }
        .replace("α", language("alpha", "alfa", "alpha", "Alpha"))
        .replace("β", language("beta", "beta", "bêta", "Beta"))
        .replace(initialism) {
            val abbreviation = it.value.uppercase()
            val letters = abbreviation.toList().joinToString(" ")
            when {
                abbreviation == "PCBS" -> language("P C Bs", "pi ci bi", "P C B", "P C B")
                language != Language.IT -> letters
                else ->
                    when (abbreviation) {
                        "PVC" -> "pi vu ci"
                        "GPL" -> "gi pi elle"
                        "HVO" -> "acca vu o"
                        "ADR" -> "a di erre"
                        "RDX" -> "erre di ics"
                        "PETN" -> "pi e ti enne"
                        "NTO" -> "enne ti o"
                        "PCB" -> "pi ci bi"
                        else -> letters
                    }
            }
        }

fun Good.narrate(hin: String, italian: Boolean): String = narrate(hin, Language.legacy(italian))

fun Good.narrate(hin: String, language: Language): String {
    val r = report(hin, language)
    val title = name(language).spokenTitle()
    val id = PlateReader.say(un, language)
    val prefix = language("Code", "Codice", "Numéro", "Nummer")
    val start = "$prefix $id. $title."
    val warning =
        if (r.uncertain && un !in genericGas)
            language(
                "Hazards vary by product.",
                "I pericoli dipendono dalla variante.",
                "Les dangers varient selon le produit.",
                "Die Gefahren hängen von der Variante ab.",
            )
        else null
    val note = if (status in setOf("ban", "noadr", "old", "new")) statusNote(language) else null
    val danger = if (un in genericGas) r.risks.first() else r.risks.joinToString(" ")
    // Each explosive division's first sentence already covers the type of blast.
    // Keep every hazard, including secondary ones and the warning for unknown variants.
    val explosion =
        when {
            adrClass == "1" &&
                r.labels.first() in setOf("1.1", "1.2", "1.3", "1.4", "1.5", "1.6") -> null
            r.explosion == unspecifiedExplosion(language) ->
                language(
                    "The number alone cannot tell you if it could explode.",
                    "Il numero non basta per dire se può esplodere.",
                    "Le numéro seul ne permet pas de dire si une explosion est possible.",
                    "Ob etwas explodieren kann, lässt sich an der Nummer allein nicht erkennen.",
                )
            else -> r.explosion.removePrefix(language("Yes. ", "Sì. ", "Oui. ", "Ja. "))
        }
    return listOfNotNull(start, note, use(language), warning, danger, explosion)
        .joinToString(" ")
        .forSpeech(language)
}
