package io.github.lengsukq.opaldesk.external

/** Only untargeted discovery can choose a different monitor; Android display IDs are not stable across plugs. */
internal inline fun <T> List<T>.selectExternalLaunchTarget(
    requestedId: Int,
    idOf: (T) -> Int,
    autoProjectable: (T) -> Boolean,
): T? = if (requestedId > 0) firstOrNull { idOf(it) == requestedId } else firstOrNull(autoProjectable) ?: firstOrNull()

/** A reserved physical projection may use Display 0 as its Presentation host, never a different output. */
internal fun physicalReservationAllowsHost(
    reserved: Boolean, requestedId: Int, actualId: Int, remote: Boolean,
): Boolean = !reserved || (requestedId > 0 && !remote && (actualId == 0 || actualId == requestedId))

/** Trackpad/foreground intents often omit an ID; an admitted renderer still belongs to its original screen. */
internal fun physicalRelaunchTarget(admitted: Boolean, ownerToken: Long, ownerDisplayId: Int, requestedId: Int): Int? = when {
    !admitted -> null
    ownerToken <= 0 -> requestedId
    ownerDisplayId <= 0 || (requestedId > 0 && requestedId != ownerDisplayId) -> null
    else -> ownerDisplayId
}
