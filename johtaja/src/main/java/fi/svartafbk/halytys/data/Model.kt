package fi.svartafbk.halytys.data

/** Hälytysviestin tulkittu sisältö. Pysyy vain tässä puhelimessa, ei koskaan palvelimelle. */
data class Alarm(
    val raw: String,
    val code: String,
    val codeField: String,
    val urgency: String,
    val hakeRaw: String,
    val hakeMillis: Long?,
    val address: String,
    val navAddress: String,
    val extraText: String,
    val units: List<String>,
    val receivedAt: Long,
    val fromTest: Boolean = false,
    /** Vieraan palokunnan nimi, jos hälytys on vieras (ei omaa yksikköä). Tyhjä = oma hälytys. */
    val guest: String = "",
) {
    val isGuest: Boolean get() = guest.isNotEmpty()

    /** Tunniste palvelimelle: pelkkä HÄKE-aika, esim. 20261025-173709. */
    val id: String get() = alarmIdFromHake(hakeRaw) ?: "t$receivedAt"

    /** Ajanlaskun alku: HÄKE-aika, tai vastaanottohetki jos aikaa ei saatu luettua. */
    val startMillis: Long get() = hakeMillis ?: receivedAt
}

data class Member(
    val id: String,
    val name: String,
    val sa: Boolean = false,
    val pi: Boolean = false,
    val ry: Boolean = false,
    val ku: Boolean = false,
    val noApp: Boolean = false,
)

enum class Resp(val key: String) {
    ON_TIME("8"), LATE("yli8"), NO("ei"), AUTO_NO("auto"), DISMISSED("ohitus");

    val coming: Boolean get() = this == ON_TIME || this == LATE

    companion object {
        fun from(key: String?): Resp? = entries.firstOrNull { it.key == key }
    }
}

data class Settings(
    val alarmNumbers: List<String> = emptyList(),
    val testNumbers: List<String> = emptyList(),
    val ownUnits: List<String> = listOf("RLU771", "RLU777", "RLU7793"),
    val importantUnits: List<String> = listOf("RLU36", "RLU37", "RLU601", "RLU701"),
    val thrStrength: Int = 4,
    val thrRy: Int = 1,
    val thrSa: Int = 2,
    val thrPi: Int = 2,
    val pintaCodes: List<String> = listOf("220", "221", "222", "223", "483", "484"),
    val holdSeconds: Int = 5,
    /** Lisätään navigointiin, jos viestin osoitteesta puuttuu kunta (esim. katkennut osoite). */
    val defaultMunicipality: String = "Raasepori",
    /** Päällikön testihälytyksen viesti. {AIKA} korvataan lähetyshetkellä. */
    val testMessage: String = "461; C; {AIKA}; Eteläinen Salontie; TESTIHÄLYTYS; RLU771",
    /** Vieraat palokunnat, rivi per palokunta: "VIRKKALA, RLU631, RLU633". */
    val guestBrigades: List<String> = emptyList(),
)

enum class UnitGroup(val title: String) {
    OWN("Omat"), IMPORTANT("Tärkeät"), GUEST("Vieraat"), RESCUE("Pelastus"), EMS("Ensihoito"),
    POLICE("Poliisi"), FACTORY("Tehdaspalokunta"), OTHER("Muut")
}

enum class BoxState { NONE, LATE_ONLY, OK }

data class StrengthBox(val label: String, val onTime: Int, val late: Int, val threshold: Int) {
    val state: BoxState
        get() = when {
            onTime >= threshold -> BoxState.OK
            onTime + late >= threshold -> BoxState.LATE_ONLY
            else -> BoxState.NONE
        }
    val text: String get() = "$onTime/$threshold" + if (late > 0) " (+$late)" else ""
}
