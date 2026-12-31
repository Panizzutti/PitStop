package io.github.panizzutti.pitstop.adr

import io.github.panizzutti.pitstop.i18n.Language

/**
 * Short public-facing explanations, not incident instructions. No plate predicts a truck's
 * condition.
 */
private val riskNames =
    mapOf(
        "1" to Terms("Explosive", "Esplosivo"),
        "1.1" to Terms("Mass explosion", "Esplosione in massa"),
        "1.2" to Terms("Explosive · fragments", "Esplosivo · proiezioni"),
        "1.3" to Terms("Explosive · fire", "Esplosivo · incendio"),
        "1.4" to Terms("Explosive · local effects", "Esplosivo · effetti locali"),
        "1.5" to Terms("Mass explosion", "Esplosione in massa"),
        "1.6" to Terms("Explosive article", "Oggetto esplosivo"),
        "2" to Terms("Gas", "Gas"),
        "2.1" to Terms("Flammable gas", "Gas infiammabile"),
        "2.2" to Terms("Non-flammable gas", "Gas non infiammabile"),
        "2.3" to Terms("Toxic gas", "Gas tossico"),
        "3" to Terms("Flammable liquid", "Liquido infiammabile"),
        "4.1" to
            Terms("Flammable solid or reactive material", "Solido infiammabile o materia reattiva"),
        "4.2" to Terms("Spontaneous ignition", "Accensione spontanea"),
        "4.3" to Terms("Water-reactive", "Reattivo con acqua"),
        "5.1" to Terms("Oxidiser", "Comburente"),
        "5.2" to Terms("Organic peroxide", "Perossido organico"),
        "6.1" to Terms("Toxic", "Tossico"),
        "6.2" to Terms("Infectious", "Infettivo"),
        "7" to Terms("Radioactive", "Radioattivo"),
        "8" to Terms("Corrosive", "Corrosivo"),
        "9" to Terms("Other hazards", "Altri pericoli"),
    )

fun riskName(label: String, italian: Boolean): String = riskName(label, Language.legacy(italian))

fun riskName(label: String, language: Language): String = riskNames.getValue(label)(language)

private val effects =
    mapOf(
        "1" to
            Terms(
                "Blast, heat and flying fragments are possible.",
                "Sono possibili onde d’urto, calore e proiezioni di frammenti.",
            ),
        "1.1" to
            Terms(
                "The entire load can be involved in an explosion.",
                "Un’esplosione può coinvolgere tutto il carico.",
            ),
        "1.2" to
            Terms(
                "An explosion can throw dangerous fragments.",
                "L’esplosione può proiettare frammenti pericolosi.",
            ),
        "1.3" to
            Terms(
                "Fire, intense heat and smaller blasts or fragments are possible.",
                "Possibili incendio, calore intenso e scoppi o proiezioni locali.",
            ),
        "1.4" to
            Terms(
                "There is an explosion hazard, usually limited to the package.",
                "Esiste un rischio di scoppio, in genere circoscritto all’imballaggio.",
            ),
        "1.5" to
            Terms(
                "Very insensitive material, still capable of a mass explosion.",
                "Materia molto poco sensibile, con rischio di esplosione in massa.",
            ),
        "1.6" to
            Terms(
                "Extremely insensitive articles. Individual items can still explode.",
                "Oggetti estremamente poco sensibili. Singoli elementi possono esplodere.",
            ),
        "2" to
            Terms(
                "A release can make the surrounding air unsafe to breathe.",
                "Una fuga può rendere l’aria pericolosa da respirare.",
            ),
        "2.1" to
            Terms(
                "A gas leak can ignite and cause serious burns.",
                "Una fuga di gas può incendiarsi e causare ustioni gravi.",
            ),
        "2.2" to
            Terms(
                "A gas release can displace oxygen and cause suffocation.",
                "Una fuoriuscita può ridurre l’ossigeno e causare asfissia.",
            ),
        "2.3" to
            Terms(
                "Inhaling the gas can cause severe poisoning.",
                "Respirare il gas può provocare gravi intossicazioni.",
            ),
        "3" to
            Terms(
                "Spilled liquid or its vapours can catch fire.",
                "Il liquido disperso o i suoi vapori possono incendiarsi.",
            ),
        "4.1" to
            Terms(
                "The material can ignite or decompose with intense heat release.",
                "La materia può incendiarsi o decomporsi liberando calore intenso.",
            ),
        "4.2" to
            Terms(
                "The material can heat up and catch fire on its own.",
                "La materia può scaldarsi e prendere fuoco spontaneamente.",
            ),
        "4.3" to
            Terms(
                "Contact with water can release flammable gases.",
                "A contatto con l’acqua può liberare gas infiammabili.",
            ),
        "5.1" to
            Terms(
                "It can start a fire or make it burn more fiercely.",
                "Può innescare o intensificare un incendio.",
            ),
        "5.2" to
            Terms(
                "It can decompose violently and release heat and gases.",
                "Può decomporsi violentemente liberando calore e gas.",
            ),
        "6.1" to
            Terms(
                "Exposure can cause serious poisoning.",
                "L’esposizione può causare gravi intossicazioni.",
            ),
        "6.2" to
            Terms(
                "Exposure can transmit disease to people or animals.",
                "L’esposizione può trasmettere malattie a persone o animali.",
            ),
        "7" to
            Terms(
                "There may be a risk of radiation exposure or contamination.",
                "Possibile esposizione a radiazioni o contaminazione radioattiva.",
            ),
        "8" to
            Terms(
                "Contact can severely burn skin and eyes or damage metals.",
                "Il contatto può ustionare pelle e occhi o danneggiare i metalli.",
            ),
        "9" to
            Terms(
                "The risks depend on the material and how it is carried.",
                "I rischi dipendono dal materiale e dalle condizioni di trasporto.",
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
                    )
                )
            un in genericGas ->
                add(
                    language(
                        "The contents are under pressure and may be flammable, toxic, corrosive or oxidising.",
                        "Il contenuto sotto pressione può essere infiammabile, tossico, corrosivo o comburente.",
                    )
                )
            un in batteryCodes ->
                add(
                    language(
                        "Damaged batteries can overheat, catch fire and release hazardous fumes.",
                        "Le batterie danneggiate possono surriscaldarsi, incendiarsi e liberare fumi pericolosi.",
                    )
                )
            un == "3082" || un == "3077" ->
                add(
                    language(
                        "A spill can pollute soil and water and harm aquatic life.",
                        "Una dispersione può contaminare il suolo e l’acqua e danneggiare gli organismi acquatici.",
                    )
                )
            hot -> {
                add(
                    language(
                        "A spill can cause severe burns from the high temperature.",
                        "Una fuoriuscita può causare gravi ustioni per l’alta temperatura.",
                    )
                )
                for (l in labels) if (l != "9") add(effects.getValue(l)(language))
            }
            un == "1845" ->
                add(
                    language(
                        "Extreme cold can injure skin. Carbon dioxide can displace oxygen.",
                        "Il freddo può ustionare la pelle. L’anidride carbonica può ridurre l’ossigeno.",
                    )
                )
            un == "2212" || un == "2590" ->
                add(
                    language(
                        "Airborne asbestos fibres can cause serious lung disease.",
                        "Le fibre di amianto disperse in aria possono provocare gravi malattie polmonari.",
                    )
                )
            un in setOf("2315", "3151", "3152", "3432") ->
                add(
                    language(
                        "A leak can cause persistent environmental contamination.",
                        "Una perdita può contaminare l’ambiente a lungo.",
                    )
                )
            un == "2211" || un == "3314" ->
                add(
                    language(
                        "The material can give off flammable vapours.",
                        "La materia può liberare vapori infiammabili.",
                    )
                )
            un == "3359" ->
                add(
                    language(
                        "Residual fumigant gas may be toxic.",
                        "I residui gassosi del trattamento possono essere tossici.",
                    )
                )
            un == "3166" ->
                add(
                    language(
                        "Fuel leaks or damage to the power system may start a fire.",
                        "Una perdita di carburante o danni all’alimentazione possono causare un incendio.",
                    )
                )
            un == "3171" ->
                add(
                    language(
                        "Damage to the power system may start a fire.",
                        "Danni al sistema di alimentazione possono causare un incendio.",
                    )
                )
            un == "2900" ->
                add(
                    language(
                        "Infectious for animals. There is a risk of spreading disease.",
                        "Infettante per gli animali. Possibile diffusione di malattie.",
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
                ),
            )
        else if (hin.startsWith("X"))
            add(
                0,
                language(
                    "The X warns of a dangerous reaction with water.",
                    "La X segnala una reazione pericolosa con l’acqua.",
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
                )
            adrClass == "1" ->
                when (labels.first()) {
                    "1.1",
                    "1.5" ->
                        language(
                            "Yes. This division has a mass explosion hazard.",
                            "Sì. Questa divisione presenta un rischio di esplosione in massa.",
                        )
                    "1.2",
                    "1.3",
                    "1.4",
                    "1.6" ->
                        language(
                            "Yes. Local explosions are possible. This division is not classed for mass explosion.",
                            "Sì. Sono possibili esplosioni locali. La divisione non indica un rischio di esplosione in massa.",
                        )
                    else ->
                        language(
                            "Yes. This is an explosive material or article.",
                            "Sì. Si tratta di una materia o di un oggetto esplosivo.",
                        )
                }
            un in batteryCodes || un == "3171" ->
                language(
                    "Overheating can rupture cells or release gases that may ignite.",
                    "Il surriscaldamento può rompere le celle o liberare gas che possono incendiarsi.",
                )
            un in genericGas ->
                language(
                    "Heated containers may burst. Some contents can also ignite.",
                    "I recipienti riscaldati possono scoppiare. Alcuni contenuti possono anche incendiarsi.",
                )
            "2.1" in labels ->
                language(
                    "Escaped gas may form an explosive cloud. A heated container can burst.",
                    "Una fuga può formare una nube esplosiva. Un recipiente riscaldato può scoppiare.",
                )
            // UN 3169 is explicitly a non-pressurised sample.
            gas && un != "3169" ->
                language(
                    "A pressurised container can burst if heated.",
                    "Un recipiente in pressione può scoppiare se riscaldato.",
                )
            releasesGasWithWater ->
                language(
                    "The gases released can catch fire or explode.",
                    "I gas liberati possono incendiarsi o esplodere.",
                )
            water ->
                language(
                    "A reaction with water can release gas and lead to fire or explosion.",
                    "La reazione con acqua può liberare gas e provocare incendi o esplosioni.",
                )
            "1" in labels || 113 in guides ->
                language(
                    "Yes. Some materials in this group can regain explosive properties.",
                    "Sì. Alcune materie di questo gruppo possono riacquistare proprietà esplosive.",
                )
            "5.2" in labels || guides.any { it in setOf(143, 145, 146, 148, 149, 150) } ->
                language(
                    "Violent decomposition may cause fire or explosion.",
                    "Una decomposizione violenta può provocare un incendio o un’esplosione.",
                )
            "5.1" in labels ->
                language(
                    "Violent reactions, including explosions, are possible.",
                    "Sono possibili reazioni violente, anche esplosive.",
                )
            "3" in labels || un in setOf("2211", "3314", "3166") ->
                language(
                    "A build-up of flammable vapour may explode. Heated containers may burst.",
                    "Un accumulo di vapori infiammabili può esplodere. I recipienti riscaldati possono scoppiare.",
                )
            guides.any { it == 170 } ->
                language(
                    "Fine metal dust can present a fire or explosion hazard.",
                    "Le polveri metalliche fini possono comportare un rischio di incendio o esplosione.",
                )
            "4.1" in labels || "4.2" in labels ->
                language(
                    "Fire is a concern. Some materials in this group can also explode.",
                    "Il rischio principale è l’incendio. Alcune materie del gruppo possono anche esplodere.",
                )
            un == "1845" ->
                language(
                    "Gas can build up and burst a sealed container.",
                    "L’accumulo di gas può far scoppiare un contenitore chiuso.",
                )
            else -> unspecifiedExplosion(language)
        }
    return Report(labels, points, blast, uncertain)
}

private fun unspecifiedExplosion(language: Language) =
    language(
        "The number does not establish an explosion risk. A damaged or heated container can still be dangerous.",
        "Il numero non basta per valutare il rischio di esplosione. Un recipiente danneggiato o caldo può comunque essere pericoloso.",
    )

fun Good.statusNote(italian: Boolean): String? = statusNote(Language.legacy(italian))

fun Good.statusNote(language: Language): String? {
    return when (status) {
        "ban" ->
            language(
                "Transport listed as prohibited in ADR 2025.",
                "Trasporto indicato come vietato nell’ADR 2025.",
            )
        "noadr" ->
            language(
                "Listed as outside the scope of ADR 2025.",
                "Voce indicata come non soggetta all’ADR 2025.",
            )
        "old" ->
            language(
                "Historical ADR 2025 entry removed in the 2027 amendments.",
                "Voce storica ADR 2025 eliminata negli emendamenti 2027.",
            )
        "new" -> language("New entry in the 2027 amendments.", "Nuova voce degli emendamenti 2027.")
        "change" ->
            language(
                "2025 and 2027 entries differ. This card includes the additional hazards and plate combinations.",
                "La voce cambia tra il 2025 e il 2027. La scheda include anche i pericoli e le combinazioni aggiunti.",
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
                "%" -> language(" percent", " per cento")
                "°c" -> language(" degrees Celsius", " gradi Celsius")
                "kpa" -> language(" kilopascals", " chilopascal")
                "wh" -> language(" watt hours", " wattora")
                else -> it.value
            }
        }
        .replace("α", language("alpha", "alfa"))
        .replace("β", language("beta", "beta"))
        .replace(initialism) {
            val abbreviation = it.value.uppercase()
            val letters = abbreviation.toList().joinToString(" ")
            when {
                abbreviation == "PCBS" -> language("P C Bs", "pi ci bi")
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
    val prefix = language("Code", "Codice")
    val start = "$prefix $id. $title."
    val warning =
        if (r.uncertain && un !in genericGas)
            language("Hazards vary by product.", "I pericoli dipendono dalla variante.")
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
                )
            else -> r.explosion.removePrefix(language("Yes. ", "Sì. "))
        }
    return listOfNotNull(start, note, use(language), warning, danger, explosion)
        .joinToString(" ")
        .forSpeech(language)
}
