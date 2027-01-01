package io.github.panizzutti.pitstop.adr

/** Public reference links. Displaying a card never contacts a third party. */
internal data class Citation(val title: String, val url: String)

internal object Sources {
    const val TABLE = "https://digitallibrary.un.org/record/4068196/files/ECE_TRANS_352-EN.pdf"
    const val NEXT = "https://unece.org/sites/default/files/2026-02/ECE-TRANS-WP15-274e.pdf"
    const val DIESEL_SUPPLEMENT =
        "https://unece.org/sites/default/files/2026-06/ECE-TRANS-WP15-274a1e_0.pdf#page=4"
    const val ERG =
        "https://www.phmsa.dot.gov/sites/phmsa.dot.gov/files/2024-04/ERG2024-Eng-Web-a.pdf"

    // The full English 2024 edition has two pages per guide, starting at PDF page 154.
    fun ergUrl(guide: Int): String {
        require(guide in 111..174)
        return ERG + "#page=" + (154 + 2 * (guide - 111))
    }

    const val DESTINATION =
        "https://re.public.polimi.it/retrieve/e0c31c09-c625-4599-e053-1705fe0aef77/depliant_analisi_dati_2015.pdf#page=34"
    const val TICINO =
        "https://www4.ti.ch/fileadmin/DT/temi/protezione_abc/documenti/Statistica_passaggi_autobotti_merci_pericolose_A2_2016.pdf#page=6"
    const val GASOLINE = "https://wwwn.cdc.gov/tsp/PHS/PHS.aspx?phsid=466&toxid=83"

    // Descriptions use A for the ADR listing and W for the English background article.
    // The following references supply additional facts for individual products.
    val materials =
        mapOf(
            "acetylene" to
                Citation(
                    "Air Products · Acetylene",
                    "https://www.airproducts.com/-/media/files/en/900/900-13-097-us-acetylene-safetygram-13.pdf#page=1",
                ),
            "petrolEngines" to
                Citation(
                    "EIA · Use of gasoline",
                    "https://www.eia.gov/energyexplained/gasoline/use-of-gasoline.php",
                ),
            "dieselEngines" to
                Citation(
                    "EIA · Use of diesel",
                    "https://www.eia.gov/energyexplained/diesel-fuel/use-of-diesel.php",
                ),
            "petroleumSpirit" to
                Citation(
                    "VWR · Petroleum spirit · UN 1268",
                    "https://www.vwr.com/us/en/product/4549845/petroleum-spirit-99-0-by-gc-c5-c6-isomers-acs-for-organic-synthesis-for-preparative-liquid-chromatography-general-laboratory-use",
                ),
            "h2refinery" to
                Citation(
                    "U.S. Dept. of Energy · Hydrogen",
                    "https://www.energy.gov/cmei/fuels/hydrogen",
                ),
            "lngTrucks" to
                Citation(
                    "U.S. Dept. of Energy · LNG trucks",
                    "https://afdc.energy.gov/vehicles/how-do-lng-cars-work",
                ),
            "paperBleach" to
                Citation(
                    "U.S. EPA · Hydrogen peroxide",
                    "https://www.epa.gov/system/files/documents/2023-03/Hydrogen%20Peroxide%20Supply%20Chain%20Profile.pdf#page=2",
                ),
            "dyes2811" to
                Citation(
                    "NJ Department of Health · UN 2811",
                    "https://www.nj.gov/health/eoh/rtkweb/documents/fs/1446.pdf#page=1",
                ),
            "zincOxide" to
                Citation(
                    "Ixom · Zinc oxide · UN 3077",
                    "https://sds.ixom.com/pdf/shess-en-mtr-UGHS-000031023401.pdf",
                ),
            "descaler" to
                Citation(
                    "Cambrian Solvents · Descaler · § 1, 14",
                    "https://www.cambriansolvents.com/wp-content/uploads/2020/09/Descaler.pdf",
                ),
            "tanning" to
                Citation(
                    "U.S. EPA · Leather tanning",
                    "https://www.epa.gov/sites/default/files/2018-03/documents/leather-tanning_dd_1982.pdf#page=91",
                ),
            "cleaner3295" to
                Citation(
                    "Chemetall · Ardrox 9 PR 50 · § 14",
                    "https://www.conro.com/downloads/Manuals/ARDROX-9-PR-50-GB-NDT-CONSUMABLE-SOLVENT-REMOVER-PRE-CLEANER-FOR-INSPECTION-25-LITRE-PAIL-SDS.pdf#page=13",
                ),
            "cleaner" to
                Citation(
                    "Chemetall · Ardrox 9 PR 50 · § 3.1",
                    "https://irss.ca/wp-content/uploads/2018/06/Ardrox-9PR50-Solvent-Technical-Information.pdf#page=1",
                ),
            "batteries" to
                Citation(
                    "U.S. EPA · Lithium-ion batteries",
                    "https://www.epa.gov/recycle/used-lithium-ion-batteries",
                ),
            "coating" to
                Citation(
                    "9H Ceramic Coating · § 14",
                    "https://seplnanomagic.com/wp-content/uploads/2023/12/SDS-9H-Ceramic-Coating.pdf#page=12",
                ),
            "air" to
                Citation(
                    "Air Liquide · ASU",
                    "https://www.airliquide.com/stories/industry/air-separation-unit-asu-how-air-liquide-produces-gases-essential-industry-and-healthcare",
                ),
            "ammonia" to
                Citation(
                    "Yara · Fertilizer Industry Handbook",
                    "https://www.yara.com/siteassets/investors/057-reports-and-presentations/other/2022/fertilizer-industry-handbook-2022.pdf",
                ),
            "argon" to
                Citation(
                    "Royal Society of Chemistry · Ar",
                    "https://periodic-table.rsc.org/element/18/argon",
                ),
            "lpg" to
                Citation(
                    "U.S. Energy Information Administration · LPG",
                    "https://www.eia.gov/energyexplained/hydrocarbon-gas-liquids/uses-of-hydrocarbon-gas-liquids.php",
                ),
            "co2" to
                Citation(
                    "Linde · CO₂",
                    "https://www.linde-gas.com/en/processes/controlled-and-modified-atmospheres/carbonating-and-de-oxygenating-beverages",
                ),
            "chlorine" to
                Citation(
                    "Royal Society of Chemistry · Cl",
                    "https://periodic-table.rsc.org/element/17/chlorine",
                ),
            "helium" to
                Citation(
                    "Royal Society of Chemistry · He",
                    "https://periodic-table.rsc.org/element/2/helium",
                ),
            "hydrogen" to
                Citation(
                    "U.S. Dept. of Energy · H₂",
                    "https://www.energy.gov/cmei/fuels/hydrogen-fuel-basics",
                ),
            "nitrogen" to
                Citation(
                    "Royal Society of Chemistry · N",
                    "https://periodic-table.rsc.org/element/7/nitrogen",
                ),
            "oxygen" to
                Citation(
                    "Royal Society of Chemistry · O",
                    "https://periodic-table.rsc.org/element/8/oxygen",
                ),
            "diesel" to
                Citation(
                    "U.S. Energy Information Administration · Diesel",
                    "https://www.eia.gov/energyexplained/diesel-fuel/",
                ),
            "hvo" to
                Citation(
                    "HOYER · HVO 100 § 14",
                    "https://media.hoyer.de/documents/11.240-1.EN_HVO_100_unversteuert.pdf",
                ),
            "renewable" to
                Citation(
                    "Neste · HVO",
                    "https://www.neste.com/products-and-innovation/neste-my-renewable-diesel/what-is-hvo",
                ),
            "gasoline" to
                Citation(
                    "U.S. Energy Information Administration · Gasoline",
                    "https://www.eia.gov/energyexplained/gasoline/",
                ),
            "kerosene" to
                Citation(
                    "U.S. Energy Information Administration · Kerosene",
                    "https://www.eia.gov/tools/glossary/index.php?id=kerosene",
                ),
            "oil" to
                Citation(
                    "U.S. Energy Information Administration · Oil",
                    "https://www.eia.gov/energyexplained/oil-and-petroleum-products/use-of-oil.php",
                ),
            "biodiesel" to
                Citation(
                    "BASF · Biodiesel",
                    "https://chemicals.basf.com/global/en/Monomers/alcoholates-for-biodiesel",
                ),
            "steel" to
                Citation(
                    "U.S. EPA · HCl",
                    "https://www.epa.gov/system/files/documents/2023-03/Hydrochloric%20Acid%20Supply%20Chain%20Profile.pdf",
                ),
            "bleach" to
                Citation(
                    "ATSDR · Hypochlorites",
                    "https://wwwn.cdc.gov/TSP/substances/ToxSubstance.aspx?toxid=192",
                ),
            "phosphor" to
                Citation(
                    "U.S. EPA · H₃PO₄",
                    "https://www.epa.gov/system/files/documents/2023-03/Phosphoric%20Acid%20Supply%20Chain%20Profile.pdf",
                ),
            "caustic" to
                Citation(
                    "U.S. EPA · NaOH",
                    "https://www.epa.gov/system/files/documents/2023-03/Sodium%20Hydroxide%20Supply%20Chain%20Profile.pdf",
                ),
            "sulfuric" to
                Citation(
                    "U.S. EPA · H₂SO₄",
                    "https://www.epa.gov/system/files/documents/2023-03/Sulfuric%20Acid%20Supply%20Chain%20Profile.pdf",
                ),
            "dry" to
                Citation(
                    "Air Liquide · CO₂",
                    "https://au.airliquide.com/products-supply-modes/industrial-gases/dry-ice",
                ),
            "jet" to
                Citation(
                    "U.S. Energy Information Administration · Jet",
                    "https://www.eia.gov/tools/glossary/index.php?id=Jet+fuel",
                ),
            "liquidH" to
                Citation(
                    "U.S. Dept. of Energy · LH₂",
                    "https://www.energy.gov/cmei/fuels/liquid-hydrogen-delivery",
                ),
            "cng" to
                Citation(
                    "U.S. Dept. of Energy · CNG",
                    "https://afdc.energy.gov/vehicles/how-do-natural-gas-class-8-trucks-work",
                ),
            "lng" to
                Citation(
                    "U.S. Energy Information Administration · LNG",
                    "https://www.eia.gov/energyexplained/natural-gas/liquefied-natural-gas.php",
                ),
            "freeze" to
                Citation(
                    "Air Liquide · ALIGAL",
                    "https://se.airliquide.com/statics/2022-09/aligal_food_cryogenic_product_sheet_en.pdf",
                ),
            "nitric" to
                Citation(
                    "U.S. EPA · HNO₃",
                    "https://gaftp.epa.gov/ap42/ch08/s08/final/c08s08_feb1998.pdf",
                ),
            "wood" to
                Citation(
                    "U.S. EPA · Composite Wood",
                    "https://www.epa.gov/formaldehyde/frequent-questions-consumers-about-formaldehyde-standards-composite-wood-products-act",
                ),
            "water" to
                Citation(
                    "U.S. CDC · H₂O",
                    "https://www.cdc.gov/drinking-water/about/how-water-treatment-works.html",
                ),
            "ferric" to
                Citation(
                    "U.S. EPA · FeCl₃",
                    "https://www.epa.gov/system/files/documents/2023-03/Ferric%20Chloride%20Supply%20Chain%20Profile.pdf",
                ),
            "bitumen" to
                Citation(
                    "Eurobitume · Asphalt Institute",
                    "https://www.asphaltinstitute.org/wp-content/uploads/The-Bitumen-Industry-A-Global-Perspective-IS-230-4th-edition-1.pdf",
                ),
            "ethanol" to
                Citation(
                    "U.S. Dept. of Energy · Ethanol",
                    "https://afdc.energy.gov/fuels/ethanol-blends",
                ),
            "nuclear" to
                Citation("U.S. NRC", "https://www.nrc.gov/materials/new-fuels/transportation"),
        )
}
