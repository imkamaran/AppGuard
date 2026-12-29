package io.github.imkamaran.appguard.policy

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.TimeZone

/**
 * Deterministic synthetic identifiers. The same (package, seed) always yields the same value, so
 * an app sees a stable identity across calls and process restarts until the user rotates the seed.
 */
object SyntheticIds {
    /** Real ANDROID_ID values (API 26+) are 64-bit numbers rendered as 16 lowercase hex digits. */
    val ANDROID_ID_FORMAT = Regex("^[0-9a-f]{16}$")
    val SEED_FORMAT = Regex("^[0-9a-f]{32}$")
    val UUID_FORMAT = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    /** Standard opt-out / zeroed Advertising ID returned by Android when tracking is disabled. */
    const val ZERO_ADVERTISING_ID = "00000000-0000-0000-0000-000000000000"

    fun newSeed(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.toHex()
    }

    fun isValidSeed(seed: String): Boolean = SEED_FORMAT.matches(seed)

    fun androidId(packageName: String, seed: String): String {
        require(isValidSeed(seed)) { "invalid seed" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("appguard/android_id/v1|$packageName|$seed".toByteArray(Charsets.UTF_8))
        var id = digest.copyOf(8).toHex()
        // An all-zero id is never handed out by Android; vanishingly unlikely, but keep the contract.
        if (id == "0000000000000000") id = "0000000000000001"
        return id
    }

    fun isValidAndroidId(value: String): Boolean = ANDROID_ID_FORMAT.matches(value)

    /** Deterministic UUIDv4-formatted Advertising ID / App Set ID derived from (package, seed). */
    fun advertisingId(packageName: String, seed: String): String {
        val d = digest("advertising_id", packageName, seed).copyOf(16)
        d[6] = ((d[6].toInt() and 0x0f) or 0x40).toByte() // version 4
        d[8] = ((d[8].toInt() and 0x3f) or 0x80).toByte() // RFC 4122 variant
        val h = d.toHex()
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20, 32)}"
    }

    fun appSetId(packageName: String, seed: String): String {
        val d = digest("app_set_id", packageName, seed).copyOf(16)
        d[6] = ((d[6].toInt() and 0x0f) or 0x40).toByte()
        d[8] = ((d[8].toInt() and 0x3f) or 0x80).toByte()
        val h = d.toHex()
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20, 32)}"
    }

    /** A router-style network name (unquoted), e.g. "TP-Link_3F2A". */
    fun wifiSsid(packageName: String, seed: String): String {
        val d = digest("wifi_ssid", packageName, seed)
        val prefix = SSID_PREFIXES[(d[0].toInt() and 0xff) % SSID_PREFIXES.size]
        return prefix + d.copyOfRange(1, 3).toHex().uppercase()
    }

    /** A unicast, globally administered access-point MAC in Android's "aa:bb:cc:dd:ee:ff" form. */
    fun wifiBssid(packageName: String, seed: String): String {
        val d = digest("wifi_bssid", packageName, seed).copyOf(6)
        d[0] = (d[0].toInt() and 0xfc).toByte()
        return d.toHex().chunked(2).joinToString(":")
    }

    /**
     * Serving-cell details for [carrier] that are stable per (package, seed, carrier) and fall in
     * the valid ranges of each radio technology, so tower-lookup databases cannot map them to the
     * device's real cell. Frequencies are taken from bands the carrier's country actually uses.
     */
    fun cell(packageName: String, seed: String, carrier: CarrierProfile): SyntheticCell {
        val d = digest("cell/${carrier.id}", packageName, seed)
        fun u(i: Int, bytes: Int): Long {
            var v = 0L
            for (k in 0 until bytes) v = (v shl 8) or (d[(i + k) % d.size].toLong() and 0xff)
            return v
        }
        val bands = CellBands.forCountry(carrier.countryIso)
        return SyntheticCell(
            tac = 1 + (u(0, 2) % 65_533).toInt(),
            eci = 1 + (u(2, 4) % 268_435_454).toInt(),
            pci = (u(6, 2) % 504).toInt(),
            earfcn = bands.earfcn[(u(8, 1) % bands.earfcn.size).toInt()],
            nci = 1 + (u(9, 5) % 68_719_476_734L),
            nrPci = (u(14, 2) % 1008).toInt(),
            nrarfcn = bands.nrarfcn[(u(16, 1) % bands.nrarfcn.size).toInt()],
            lac = 1 + (u(17, 2) % 65_533).toInt(),
            gsmCid = 1 + (u(19, 2) % 65_534).toInt(),
            arfcn = bands.arfcn[(u(21, 1) % bands.arfcn.size).toInt()],
            bsic = (u(22, 1) % 64).toInt(),
            umtsCid = 1 + (u(23, 4) % 268_435_454).toInt(),
            psc = (u(27, 2) % 512).toInt(),
            uarfcn = bands.uarfcn[(u(29, 1) % bands.uarfcn.size).toInt()],
            cpid = (u(30, 1) % 128).toInt(),
        )
    }

    private fun digest(kind: String, packageName: String, seed: String): ByteArray {
        require(isValidSeed(seed)) { "invalid seed" }
        return MessageDigest.getInstance("SHA-256").digest("appguard/$kind/v1|$packageName|$seed".toByteArray(Charsets.UTF_8))
    }

    private val SSID_PREFIXES = listOf("TP-Link_", "NETGEAR", "Linksys", "ASUS_", "HUAWEI-", "Vodafone-", "FRITZ!Box ", "eero-")

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xff
            out.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return out.toString()
    }

    private val HEX = "0123456789abcdef".toCharArray()
}

/** Serving-cell identity values reported in place of the real cell; see [SyntheticIds.cell]. */
data class SyntheticCell(
    /** LTE/NR tracking area code (16 bit). */
    val tac: Int,
    /** LTE E-UTRAN cell identity (28 bit). */
    val eci: Int,
    /** LTE physical cell id (0..503). */
    val pci: Int,
    val earfcn: Int,
    /** NR cell identity (36 bit). */
    val nci: Long,
    /** NR physical cell id (0..1007). */
    val nrPci: Int,
    val nrarfcn: Int,
    /** GSM/UMTS/TD-SCDMA location area code (16 bit). */
    val lac: Int,
    /** GSM cell id (16 bit). */
    val gsmCid: Int,
    val arfcn: Int,
    val bsic: Int,
    /** UMTS/TD-SCDMA cell id (28 bit). */
    val umtsCid: Int,
    /** UMTS primary scrambling code (0..511). */
    val psc: Int,
    val uarfcn: Int,
    /** TD-SCDMA cell parameter id (0..127). */
    val cpid: Int,
)

/** Downlink channel numbers of bands commonly deployed in a country. */
internal class CellBands(val earfcn: List<Int>, val nrarfcn: List<Int>, val arfcn: List<Int>, val uarfcn: List<Int>) {
    companion object {
        private val US = CellBands(
            earfcn = listOf(700, 2050, 5110, 5230, 66_786), // B2, B4, B12, B13, B66
            nrarfcn = listOf(126_400, 520_110, 650_000), // n71, n41, n77
            arfcn = listOf(128, 190, 512, 661), // GSM850, PCS1900
            uarfcn = listOf(4385, 9800), // B5, B2
        )
        private val EUROPE = CellBands(
            earfcn = listOf(100, 1300, 1849, 3050, 6300), // B1, B3, B3, B7, B20
            nrarfcn = listOf(151_600, 428_000, 636_666), // n28, n1, n78
            arfcn = listOf(10, 62, 100, 736), // GSM900, DCS1800
            uarfcn = listOf(10_588, 10_713, 2950), // B1, B1, B8
        )
        private val JAPAN = CellBands(
            earfcn = listOf(100, 1500, 6000), // B1, B3, B19
            nrarfcn = listOf(643_334, 650_000, 720_000), // n78, n77, n79
            arfcn = listOf(10), // no GSM in Japan; only used if an app asks a GSM identity
            uarfcn = listOf(10_700, 412), // B1, B19
        )

        fun forCountry(iso: String): CellBands = when (iso) {
            "us", "ca" -> US
            "jp" -> JAPAN
            else -> EUROPE
        }
    }
}

/**
 * Internally consistent device identities for android.os.Build. The basic fields (manufacturer,
 * brand, model, device, product) are always applied in Simulate; the extended fields (build id,
 * fingerprint, hardware, board, display, incremental, SoC) only when the full build profile is on.
 */
data class DeviceProfile(
    val id: String,
    val label: String,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val product: String,
    val hardware: String = "",
    val board: String = "",
    /** Build.ID, e.g. "UQ1A.240205.004". */
    val buildId: String = "",
    /** Build.DISPLAY; Pixels show the build id, Samsung appends the incremental. */
    val display: String = "",
    /** Build.VERSION.INCREMENTAL. */
    val incremental: String = "",
    val socManufacturer: String = "",
    val socModel: String = "",
) {
    fun isWellFormed(): Boolean = listOf(manufacturer, brand, model, device, product).all { it.isPrintable() }

    fun hasExtendedFields(): Boolean = listOf(hardware, board, buildId, display, incremental).all { it.isPrintable() }

    /**
     * Build.FINGERPRINT for this device running [release] (the real Build.VERSION.RELEASE), so the
     * fingerprint never claims a different Android version than Build.VERSION.SDK_INT.
     */
    fun fingerprint(release: String): String = "$brand/$product/$device:$release/$buildId/$incremental:user/release-keys"

    private fun String.isPrintable() = isNotBlank() && length <= 64 && all { c -> c.code in 0x20..0x7e }
}

object DeviceProfiles {
    const val DEFAULT_ID = "pixel_7"

    val ALL: List<DeviceProfile> = listOf(
        DeviceProfile(
            "pixel_7", "Google Pixel 7", "Google", "google", "Pixel 7", "panther", "panther",
            hardware = "panther", board = "panther", buildId = "UQ1A.240205.004", display = "UQ1A.240205.004",
            incremental = "11269751", socManufacturer = "Google", socModel = "GS201",
        ),
        DeviceProfile(
            "pixel_8", "Google Pixel 8", "Google", "google", "Pixel 8", "shiba", "shiba",
            hardware = "shiba", board = "shiba", buildId = "AP1A.240305.019.A1", display = "AP1A.240305.019.A1",
            incremental = "11480754", socManufacturer = "Google", socModel = "Tensor G3",
        ),
        DeviceProfile(
            "galaxy_s23", "Samsung Galaxy S23", "samsung", "samsung", "SM-S911B", "dm1q", "dm1qxxx",
            hardware = "qcom", board = "kalama", buildId = "UP1A.231005.007", display = "UP1A.231005.007.S911BXXS3BWL1",
            incremental = "S911BXXS3BWL1", socManufacturer = "QTI", socModel = "SM8550",
        ),
        DeviceProfile(
            "galaxy_a54", "Samsung Galaxy A54 5G", "samsung", "samsung", "SM-A546B", "a54x", "a54xnseea",
            hardware = "s5e8835", board = "s5e8835", buildId = "UP1A.231005.007", display = "UP1A.231005.007.A546BXXS6BWL1",
            incremental = "A546BXXS6BWL1", socManufacturer = "Samsung", socModel = "s5e8835",
        ),
        DeviceProfile(
            "moto_g54", "Motorola moto g54 5G", "motorola", "motorola", "moto g54 5G", "cancunf", "cancunf_g",
            hardware = "mt6855", board = "cancunf", buildId = "U1TDS34.94-12-7-4", display = "U1TDS34.94-12-7-4",
            incremental = "e4b7c", socManufacturer = "Mediatek", socModel = "MT6855",
        ),
    )

    fun byId(id: String): DeviceProfile? = ALL.firstOrNull { it.id == id }
}

/** A mobile carrier as TelephonyManager reports it: MCC+MNC, display name and ISO country. */
data class CarrierProfile(
    val id: String,
    val label: String,
    val mccMnc: String,
    val name: String,
    val countryIso: String,
    val defaultLanguageTag: String = LocaleProfiles.DEFAULT_TAG,
    val defaultTimeZoneId: String = LocaleProfiles.DEFAULT_TZ,
) {
    /** MCC, the first three digits of [mccMnc], as ServiceState and the cell identity int getters report it. */
    val mcc: Int get() = mccMnc.take(3).toInt()

    /** MNC, the digits after the MCC, as the cell identity int getters report it. */
    val mnc: Int get() = mccMnc.drop(3).toInt()

    /** MCC as the cell identity getMccString getter reports it. */
    val mccString: String get() = mccMnc.take(3)

    /** MNC as the cell identity getMncString getter reports it. */
    val mncString: String get() = mccMnc.drop(3)

    fun isWellFormed(): Boolean =
        mccMnc.length in 5..6 && mccMnc.all { it.isDigit() } && name.isNotBlank() && countryIso.length == 2 && countryIso.all { it in 'a'..'z' }
}

object CarrierProfiles {
    const val DEFAULT_ID = "tmobile_us"

    val ALL: List<CarrierProfile> = listOf(
        CarrierProfile("tmobile_us", "T-Mobile (US)", "310260", "T-Mobile", "us", "en-US", "America/New_York"),
        CarrierProfile("verizon_us", "Verizon (US)", "311480", "Verizon", "us", "en-US", "America/Chicago"),
        CarrierProfile("vodafone_uk", "Vodafone (UK)", "23415", "Vodafone UK", "gb", "en-GB", "Europe/London"),
        CarrierProfile("telekom_de", "Telekom (Germany)", "26201", "Telekom.de", "de", "de-DE", "Europe/Berlin"),
        CarrierProfile("orange_fr", "Orange (France)", "20801", "Orange F", "fr", "fr-FR", "Europe/Paris"),
        CarrierProfile("ntt_jp", "NTT Docomo (Japan)", "44010", "docomo", "jp", "ja-JP", "Asia/Tokyo"),
    )

    fun byId(id: String): CarrierProfile? = ALL.firstOrNull { it.id == id }
}

data class LocaleProfile(val tag: String, val label: String, val timeZoneId: String)

object LocaleProfiles {
    const val DEFAULT_TAG = "en-US"
    const val DEFAULT_TZ = "America/New_York"

    val LOCALES: List<Pair<String, String>> = listOf(
        "en-US" to "English (United States)",
        "en-GB" to "English (United Kingdom)",
        "en-CA" to "English (Canada)",
        "en-AU" to "English (Australia)",
        "de-DE" to "Deutsch (Deutschland)",
        "fr-FR" to "Français (France)",
        "es-ES" to "Español (España)",
        "it-IT" to "Italiano (Italia)",
        "ja-JP" to "日本語 (日本)",
        "ko-KR" to "한국어 (대한민국)",
        "pt-BR" to "Português (Brasil)",
        "nl-NL" to "Nederlands (Nederland)",
    )

    val TIME_ZONES: List<String> = listOf(
        "UTC",
        "America/New_York",
        "America/Chicago",
        "America/Denver",
        "America/Los_Angeles",
        "America/Toronto",
        "America/Sao_Paulo",
        "Europe/London",
        "Europe/Paris",
        "Europe/Berlin",
        "Europe/Madrid",
        "Europe/Rome",
        "Europe/Amsterdam",
        "Asia/Dubai",
        "Asia/Singapore",
        "Asia/Tokyo",
        "Asia/Seoul",
        "Australia/Sydney",
    )

    fun isValidLanguageTag(tag: String): Boolean {
        if (tag.isBlank() || tag.length > 32) return false
        val l = Locale.forLanguageTag(tag)
        return l.language.isNotBlank() && l.language != "und"
    }

    fun isValidTimeZone(id: String): Boolean =
        id.isNotBlank() && id.length <= 64 && (id == "UTC" || id in TimeZone.getAvailableIDs())
}

/**
 * One-tap coherent identity bundle: aligns Device Profile, Carrier, Locale/Time Zone,
 * Location coordinates, Android ID, Advertising ID and Wi-Fi identity.
 */
data class IdentityPersona(
    val id: String,
    val label: String,
    val summary: String,
    val deviceProfileId: String,
    val carrierProfileId: String,
    val languageTag: String,
    val timeZoneId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float = 12f,
    val altitudeMeters: Double? = null,
)

object IdentityPersonas {
    val ALL: List<IdentityPersona> = listOf(
        IdentityPersona(
            "uk_vodafone", "UK · Vodafone · Galaxy S23", "London, en-GB, Europe/London",
            "galaxy_s23", "vodafone_uk", "en-GB", "Europe/London", 51.5074, -0.1278, 12f, 15.0,
        ),
        IdentityPersona(
            "us_tmobile", "US · T-Mobile · Pixel 8", "New York, en-US, America/New_York",
            "pixel_8", "tmobile_us", "en-US", "America/New_York", 40.7580, -73.9855, 10f, 12.0,
        ),
        IdentityPersona(
            "de_telekom", "DE · Telekom · Galaxy A54", "Berlin, de-DE, Europe/Berlin",
            "galaxy_a54", "telekom_de", "de-DE", "Europe/Berlin", 52.5200, 13.4050, 14f, 34.0,
        ),
        IdentityPersona(
            "fr_orange", "FR · Orange · Pixel 7", "Paris, fr-FR, Europe/Paris",
            "pixel_7", "orange_fr", "fr-FR", "Europe/Paris", 48.8584, 2.2945, 12f, 35.0,
        ),
        IdentityPersona(
            "jp_docomo", "JP · Docomo · Pixel 8", "Tokyo, ja-JP, Asia/Tokyo",
            "pixel_8", "ntt_jp", "ja-JP", "Asia/Tokyo", 35.6762, 139.6503, 10f, 40.0,
        ),
    )

    fun byId(id: String): IdentityPersona? = ALL.firstOrNull { it.id == id }

    fun apply(persona: IdentityPersona, existing: AppPolicy, newSeed: String = SyntheticIds.newSeed()): AppPolicy =
        existing.copy(
            enabled = true,
            location = existing.location.copy(
                mode = Mode.SIMULATE,
                latitude = persona.latitude,
                longitude = persona.longitude,
                accuracyMeters = persona.accuracyMeters,
                altitudeMeters = persona.altitudeMeters,
            ),
            network = existing.network.copy(mode = Mode.SIMULATE),
            telephony = existing.telephony.copy(mode = Mode.SIMULATE, carrierProfile = persona.carrierProfileId),
            identifiers = existing.identifiers.copy(
                androidId = Mode.SIMULATE,
                deviceInfo = Mode.SIMULATE,
                deviceProfile = persona.deviceProfileId,
                fullBuildProfile = true,
                advertisingId = Mode.SIMULATE,
                seed = newSeed,
            ),
            locale = existing.locale.copy(
                mode = Mode.SIMULATE,
                matchCarrier = true,
                languageTag = persona.languageTag,
                timeZoneId = persona.timeZoneId,
            ),
        )
}
