package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.europe.PumpQuery
import io.github.panizzutti.pitstop.europe.westernFeeds
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class WesternTest {
    private fun feed(code: String) = westernFeeds.single { it.country == code }

    @Test
    fun lookupsKeepCoordinatesLocalAndNeverInferHvo() {
        for (f in westernFeeds) {
            assertFalse(f.sharesArea)
            assertFalse("HVO" in f.fuels)
            assertTrue(
                f.lookup(PumpQuery(44.0, 0.0, "HVO")) { _, _ -> error("unexpected download") }
                    .isEmpty()
            )
        }
    }

    private fun archive(xml: String): ByteArray =
        ByteArrayOutputStream()
            .apply {
                ZipOutputStream(this).use { zip ->
                    zip.putNextEntry(ZipEntry("PrixCarburants_instantane_ruptures.xml"))
                    zip.write(xml.toByteArray(Charsets.ISO_8859_1))
                }
            }
            .toByteArray()

    @Test
    fun francePreservesFractionalCoordinatesAccentsAndProductDatesAndChecksOutagesInEitherOrder() {
        val zip =
            archive(
                """
                <?xml version="1.0" encoding="ISO-8859-1" standalone="yes"?>
                <pdv_liste>
                  <pdv id="012" latitude="4880012.5" longitude="-101000.5" cp="35123">
                    <adresse>Rue du Marché &amp; Cie</adresse><ville>Fougères</ville>
                    <prix nom="Gazole" maj="2026-03-20 23:15:00" valeur="1.859"/>
                    <rupture nom="SP95" fin=""/>
                    <prix nom="SP95" maj="2026-03-21 09:00:00" valeur="1.805"/>
                    <prix nom="SP98" maj="2026-03-22 14:25:00" valeur="1.927"/>
                    <prix nom="E10" maj="2026-03-22 14:25:00" valeur="1.768"/>
                <rupture fuel="E10" fin="2099-12-30 20:00:00"/>
                <rupture nom="SP98" fin="2012-01-01 22:00:00"/>
                <rupture nom="SP98" debut="2099-01-01 00:00:00" fin=""/>
                    <prix nom="E85" maj="2026-03-23 09:00:00" valeur="0.850"/>
                    <prix nom="GPLc" maj="2026-03-23 09:00:00" valeur="0.982"/>
                  </pdv>
                  <pdv id="13" latitude="4880011" longitude="-101001">
                    <adresse>Rue Haute</adresse><prix nom="Gazole" maj="2026-03-21 01:00:00" valeur="1.889"/>
                    <fermeture fin=""/>
                  </pdv>
                  <pdv id="14" latitude="4520000" longitude="10000">
                    <ville>Loin</ville><prix nom="Gazole" maj="2026-03-21 01:00:00" valeur="1.111"/>
                  </pdv>
                </pdv_liste>
                """
                    .trimIndent()
            )
        fun offer(fuel: String) =
            feed("FR")
                .lookup(PumpQuery(48.8, -1.01, fuel, 1.0)) { url, _ ->
                    assertEquals("https://donnees.roulez-eco.fr/opendata/instantane_ruptures", url)
                    zip
                }
                .single()
        val diesel = offer("Diesel")
        assertEquals("fr-012", diesel.id)
        assertEquals("Rue du Marché & Cie", diesel.name)
        assertEquals("35123 Fougères", diesel.address)
        assertEquals(48.800125, diesel.lat, 1e-8)
        assertEquals(-1.010005, diesel.lon, 1e-8)
        assertEquals(1.859, diesel.price, 1e-8)
        assertEquals("2026-03-20", diesel.date)
        assertEquals("SP98", offer("Benzina").product)
        assertEquals("2026-03-22", offer("Benzina").date)
        assertEquals("E85", offer("E85").product)
        assertEquals("GPLc", offer("GPL").product)
    }

    @Test
    fun franceRejectsDoctypeBeforeInvokingTheParser() {
        val zip = archive("""<!DOCTYPE pdv_liste [<!ENTITY x "test">]><pdv_liste></pdv_liste>""")
        assertThrows(IOException::class.java) {
            feed("FR").lookup(PumpQuery(48.0, 2.0, "Diesel")) { _, _ -> zip }
        }
    }

    @Test
    fun franceBoundsExpandedSizeEvenWhenTheZipIsSmall() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("PrixCarburants_instantane_ruptures.xml"))
            zip.write("<pdv_liste>".encodeToByteArray())
            val block = ByteArray(8192) { 32 }
            repeat(3072) { zip.write(block) }
            zip.write("</pdv_liste>".encodeToByteArray())
        }
        assertThrows(IOException::class.java) {
            feed("FR").lookup(PumpQuery(48.0, 2.0, "Diesel")) { _, _ -> out.toByteArray() }
        }
    }

    @Test
    fun spainRestrictsPublicRoadProductsAndReportsSnapshotDay() {
        fun offers(fuel: String) =
            feed("ES").lookup(PumpQuery(40.0, -3.0, fuel)) { url, _ ->
                assertEquals(
                    "https://energia.serviciosmin.gob.es/ServiciosRESTCarburantes/PreciosCarburantes/EstacionesTerrestres/",
                    url,
                )
                """
                {"ResultadoConsulta":"OK","Fecha":"02\/01\/2026 10:00:00","ListaEESSPrecio":[
                  {"IDEESS":"7","Rótulo":"Petróleo","Tipo Venta":"P","C.P.":"10001","Dirección":"Calle A","Localidad":"Ávila",
                   "Latitud":"40,002","Longitud (WGS84)":"-3,021","Precio Gasoleo A":"1,449","Precio Gasoleo Premium":"1,512",
                   "Precio Gasoleo B":"0,990","Precio Diésel Renovable":"1,300","Precio Biodiesel":"1,260",
                   "Precio Gasolina 95 E5":"1,420","Precio Gasolina 98 E5":"1,550","Precio Gasolina 95 E10":"1,425",
                   "Precio Gasolina 95 E25":"1,010","Precio Gasolina 95 E85":"0,890","Precio Gases licuados del petróleo":"0,958"},
                  {"IDEESS":"8","Rótulo":"Otra","Tipo Venta":"R","Latitud":"40","Longitud (WGS84)":"-3","Precio Gasoleo A":"1,109"},
                  {"IDEESS":"9","Rótulo":"Lejos","Tipo Venta":"P","Latitud":"42","Longitud (WGS84)":"-3","Precio Gasoleo A":"1,301"},
                  {"IDEESS":"10","Rótulo":"Vacía","Tipo Venta":"P","Latitud":"40","Longitud (WGS84)":"-3","Precio Gasoleo A":"0,000","Precio Gasoleo Premium":"NaN"}
                ]}
                """
                    .trimIndent()
                    .encodeToByteArray()
            }
        val diesel = offers("Diesel")
        assertEquals(listOf(1.449, 1.512), diesel.map { it.price })
        assertTrue(
            diesel.all { it.id == "es-7" && it.date == "2026-01-02" && it.name == "Petróleo" }
        )
        assertEquals(listOf(1.420, 1.425, 1.550), offers("Benzina").map { it.price }.sorted())
        assertEquals(0.890, offers("E85").single().price, 1e-8)
        assertEquals(0.958, offers("GPL").single().price, 1e-8)
    }

    private fun portugal(product: String, count: Int = 1, stamp: String = "2026-06-30 23:51") =
        """
        {"status":true,"resultado":[{
          "Id":42,"Nome":"Estação","Preco":"1,659 €","Combustivel":"$product","Morada":"Rua A","CodPostal":null,
          "Localidade":null,"Municipio":"Évora","DataAtualizacao":"$stamp","Latitude":38.58,"Longitude":-7.91,"Quantidade":$count
        }]}
        """
            .trimIndent()
            .encodeToByteArray()

    @Test
    fun portugalDisplaysTheSourcesLocalTimeAndVerifiesProducts() {
        fun offers(fuel: String, product: String, ids: String) =
            feed("PT").lookup(PumpQuery(38.58, -7.91, fuel)) { url, _ ->
                assertEquals(
                    "https://precoscombustiveis.dgeg.gov.pt/api/PrecoComb/PesquisarPostos?idsTiposComb=$ids&qtdPorPagina=25000&pagina=1",
                    url,
                )
                portugal(product)
            }
        val diesel = offers("Diesel", "Gasóleo simples", "2101,2105").single()
        assertEquals("pt-42", diesel.id)
        assertEquals("2026-06-30", diesel.date)
        assertEquals("DGEG · 23:51 PT", diesel.source)
        assertEquals("Rua A Évora", diesel.address)
        assertEquals(1.659, diesel.price, 1e-8)
        assertTrue(offers("Diesel", "Biodiesel B15", "2101,2105").isEmpty())
        assertEquals("GPL Auto", offers("GPL", "GPL Auto", "1120").single().product)
        assertEquals(
            "Gasolina 98",
            offers("Benzina", "Gasolina 98", "3201,3205,3400,3405").single().product,
        )
    }

    @Test
    fun portugalRejectsTruncationAndUnusableTimestamps() {
        val q = PumpQuery(38.58, -7.91, "Diesel")
        assertThrows(IOException::class.java) {
            feed("PT").lookup(q) { _, _ -> portugal("Gasóleo simples", count = 2) }
        }
        assertTrue(
            feed("PT")
                .lookup(q) { _, _ -> portugal("Gasóleo simples", stamp = "2026-02-31 13:15") }
                .isEmpty()
        )
    }
}
