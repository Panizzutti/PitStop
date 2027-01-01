package io.github.panizzutti.pitstop.data

import kotlinx.serialization.Serializable

/** DPF units remain independent. A regeneration threshold is not a measure of soot or ash. */
@Serializable
data class FilterReading(
    val sootG: Double? = null,
    val openGL: Double? = null,
    val closedGL: Double? = null,
    val pressureMbar: Double? = null,
    val sinceKm: Double? = null,
    val mean10Km: Double? = null,
    val ashPercent: Double? = null,
    val requested: Boolean? = null,
    val allowed: Boolean? = null,
    val running: Boolean? = null,
    val active: Boolean? = null,
    val threshold: Double? = null,
    val averageKm: Double? = null,
    val averageMinutes: Double? = null,
    val inletC: Double? = null,
    val outletC: Double? = null,
    val psaPressure: Boolean? = null,
    // These are distinct sensing locations. A pre-catalyst value is never a DPF value.
    val preCatInC: Double? = null,
    val preCatOutC: Double? = null,
    val deNoxC: Double? = null,
    val egt1C: Double? = null,
    val egt2C: Double? = null,
    val egt3C: Double? = null,
    val egt4C: Double? = null,
    val sootLittleEndian: Boolean? = null,
) {
    fun present() = this != FilterReading()

    fun validate() {
        require(present())
        require(sootG == null || sootG in 0.0..512.0)
        require(listOfNotNull(openGL, closedGL).all { it in 0.0..64.0 })
        require(pressureMbar == null || pressureMbar in -32768.0..32767.0)
        require(listOfNotNull(sinceKm, mean10Km).all { it in 0.0..4096.0 })
        require(listOfNotNull(ashPercent, threshold).all { it in 0.0..100.0 })
        require(listOfNotNull(averageKm, averageMinutes).all { it in 0.0..65535.0 })
        require(
            listOfNotNull(inletC, outletC, egt1C, egt2C, egt3C, egt4C).all { it in -40.0..6513.5 }
        )
        require(listOfNotNull(preCatInC, preCatOutC, deNoxC).all { it in -60.0..1300.0 })
        require(sootLittleEndian == null || sootG != null)
        require(active == null || running == true)
        require(psaPressure == null || pressureMbar != null)
    }
}
