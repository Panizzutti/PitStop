package io.github.panizzutti.pitstop.data

import kotlinx.serialization.json.*

/** A missing row is different from an explicit {}. Never shift an amount onto another image. */
internal object PhotoResult {
    private val keys =
        setOf(
            "total",
            "quantity",
            "price",
            "currency",
            "unit",
            "date",
            "station",
            "fuel",
            "odometer",
            "distanceUnit",
            "type",
            "classification",
        )

    fun rows(answer: String, expected: Int): List<JsonObject?>? {
        if (expected !in 1..10 || answer.length !in 2..8000) return null
        val body =
            answer
                .trim()
                .removePrefix("\u0060\u0060\u0060json")
                .removePrefix("\u0060\u0060\u0060")
                .removeSuffix("\u0060\u0060\u0060")
                .trim()
        val decoded = runCatching { Json.parseToJsonElement(body) }.getOrNull()
        val rows =
            when (decoded) {
                is JsonObject -> listOf(decoded)
                is JsonArray -> decoded.toList()
                else -> return null
            }
        if (rows.size != expected) return null
        return rows.map { it as? JsonObject }
    }

    private val pumps =
        setOf(
            "fuel",
            "pump",
            "receipt",
            "fuel pump",
            "fuel receipt",
            "fuel dispenser",
            "fuel pump or receipt",
        )
    private val odometers = setOf("odometer", "total odometer", "vehicle dashboard", "dashboard")
    private val optional = setOf("date", "station", "fuel", "currency", "unit")
    private val unknown = setOf("n/a", "na", "none", "unknown", "null", "not visible", "")

    /**
     * Some local models wrap a single valid result in its class name. Accept one such wrapper,
     * never conflicting metadata, mixed classes or strings in numeric fields.
     */
    private fun canonical(input: JsonObject): JsonObject? {
        val wrapped = input.entries.filter { it.value is JsonObject }
        if (wrapped.size > 1) return null
        val body =
            wrapped.singleOrNull()?.let { (wrapper, value) ->
                val nested = value.jsonObject
                val extra = input - wrapper
                if (
                    extra.any { (key, v) ->
                        key !in optional || nested[key]?.let { it != v } == true
                    }
                )
                    return null
                val role = wrapper.lowercase().trim()
                if (
                    role !in pumps && role !in odometers ||
                        ("odometer" in nested) != (role in odometers)
                )
                    return null
                JsonObject(extra + nested)
            } ?: input
        val mileage = body["odometer"]?.let { it != JsonNull } == true
        for (key in listOf("type", "classification")) {
            val value = body[key] ?: continue
            val role = (value as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() ?: return null
            if (role !in if (mileage) odometers else pumps) return null
        }
        for (key in listOf("total", "price", "quantity", "odometer")) {
            val value = body[key] ?: continue
            if (value !is JsonPrimitive || value.isString) return null
        }
        return JsonObject(
            body.filterNot { (key, value) ->
                key in optional &&
                    value is JsonPrimitive &&
                    value.content.trim().lowercase() in unknown
            }
        )
    }

    fun receipt(input: JsonObject, task: PhotoTask, context: PhotoContext): Receipt? {
        val row = canonical(input) ?: return null
        if (row.keys.any { it !in keys }) return null
        val parsed =
            runCatching {
                codec.decodeFromJsonElement<Receipt>(JsonObject(row - "type" - "classification"))
            }
                .getOrNull() ?: return null
        if (parsed.odometer != null) {
            if (
                task == PhotoTask.FUEL ||
                    parsed.quantity != null ||
                    parsed.price != null ||
                    parsed.total != null ||
                    parsed.odometer % 1 != 0.0 ||
                    parsed.distanceUnit !in listOf("km", "mi")
            )
                return null
            val choice = OdoChoice(parsed.odometer, parsed.distanceUnit, 10)
            if (context.choose(listOf(choice)).isEmpty()) return null
            return Receipt(odometer = parsed.odometer, distanceUnit = parsed.distanceUnit)
        }
        if (task == PhotoTask.MILEAGE || parsed.distanceUnit != null) return null
        val r = context.pump(parsed)
        if (!PumpValues.complete(r)) return null
        if (parsed.currency != null && r.currency == null || parsed.unit != null && r.unit == null)
            return null
        return r
    }
}
