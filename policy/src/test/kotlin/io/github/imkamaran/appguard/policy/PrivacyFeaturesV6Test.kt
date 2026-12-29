package io.github.imkamaran.appguard.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

class PrivacyFeaturesV6Test {
    private val pkg = "com.example.target"
    private val seed = "0123456789abcdef0123456789abcdef"
    private val base = AppPolicy(packageName = pkg, enabled = true, identifiers = IdentifierPolicy(seed = seed))

    private fun resolve(p: AppPolicy, g: GlobalSettings = GlobalSettings()) = PolicyResolver.resolve(pkg, p, g)!!

    @Test
    fun advertisingRestrictIsZeroedAndSimulateIsStableUuid() {
        val r = resolve(base.copy(identifiers = base.identifiers.copy(advertisingId = Mode.RESTRICT))).effective
        assertEquals(SyntheticIds.ZERO_ADVERTISING_ID, r.syntheticAdId)
        val s1 = resolve(base.copy(identifiers = base.identifiers.copy(advertisingId = Mode.SIMULATE))).effective
        val s2 = resolve(base.copy(identifiers = base.identifiers.copy(advertisingId = Mode.SIMULATE))).effective
        assertEquals(s1.syntheticAdId, s2.syntheticAdId)
        assertTrue(SyntheticIds.UUID_FORMAT.matches(s1.syntheticAdId!!))
        assertEquals('4', s1.syntheticAdId!![14]) // UUID version 4
        assertNotEquals(s1.syntheticAdId, s1.syntheticAppSetId)
    }

    @Test
    fun advertisingDefaultFollowsCategoryDefault() {
        val g = GlobalSettings(defaults = CategoryDefaults(advertising = Mode.RESTRICT))
        assertEquals(Mode.RESTRICT, resolve(base, g).effective.advertising)
        assertEquals(Mode.ALLOW, resolve(base).effective.advertising)
    }

    @Test
    fun localeFollowsCarrierWhenMatching() {
        val p = base.copy(
            telephony = TelephonyPolicy(Mode.SIMULATE, "ntt_jp"),
            locale = LocalePolicy(Mode.SIMULATE, matchCarrier = true, languageTag = "en-GB", timeZoneId = "Europe/London"),
        )
        val e = resolve(p).effective
        assertEquals("ja-JP", e.localeTag)
        assertEquals("Asia/Tokyo", e.timeZoneId)
        val manual = resolve(p.copy(locale = p.locale.copy(matchCarrier = false))).effective
        assertEquals("en-GB", manual.localeTag)
        assertEquals("Europe/London", manual.timeZoneId)
    }

    @Test
    fun invalidLocaleFailsOpen() {
        val r = resolve(base.copy(locale = LocalePolicy(Mode.SIMULATE, matchCarrier = false, languageTag = "en-US", timeZoneId = "Mars/Olympus")))
        assertEquals(Mode.ALLOW, r.effective.locale)
        assertNull(r.effective.timeZoneId)
        assertTrue(r.issues.any { it.contains("Locale") })
    }

    @Test
    fun localeDefaultIsAllowEvenWhenOtherDefaultsRestrict() {
        val g = GlobalSettings(defaults = CategoryDefaults(location = Mode.RESTRICT, media = Mode.RESTRICT))
        assertEquals(Mode.ALLOW, resolve(base, g).effective.locale)
    }

    @Test
    fun mediaRestrictionMapsSourcesToCollections() {
        val partial = resolve(base.copy(media = MediaPolicy(mediaStoreMode = Mode.RESTRICT, restrictedMediaSources = setOf("images")))).effective
        assertEquals(setOf("images"), partial.restrictedMediaCollections)
        val all = resolve(base.copy(media = MediaPolicy(mediaStoreMode = Mode.RESTRICT))).effective
        assertTrue(all.restrictedMediaCollections.containsAll(setOf("images", "video", "audio", "file", "downloads")))
        val none = resolve(base.copy(media = MediaPolicy(mediaStoreMode = Mode.RESTRICT, restrictedMediaSources = emptySet())))
        assertEquals(Mode.ALLOW, none.effective.mediaStore)
    }

    @Test
    fun cameraAndMicDefaultsComeFromMediaDefault() {
        val e = resolve(base, GlobalSettings(defaults = CategoryDefaults(media = Mode.RESTRICT))).effective
        assertEquals(Mode.RESTRICT, e.camera)
        assertEquals(Mode.RESTRICT, e.microphone)
        assertTrue(Category.MEDIA in PolicySummary.activeCategories(e))
    }

    @Test
    fun appListKeepsOnlyValidAllowedPackages() {
        val e = resolve(base.copy(appList = AppListPolicy(Mode.RESTRICT, setOf("com.example.ok", "not a package")))).effective
        assertEquals(Mode.RESTRICT, e.appList)
        assertEquals(setOf("com.example.ok"), e.visiblePackages)
        assertTrue(Category.APPS in PolicySummary.activeCategories(e))
    }

    @Test
    fun fullBuildProfileNeedsSimulatedDeviceInfo() {
        val off = resolve(base.copy(identifiers = base.identifiers.copy(fullBuildProfile = true))).effective
        assertFalse(off.fullBuildProfile)
        val on = resolve(base.copy(identifiers = base.identifiers.copy(deviceInfo = Mode.SIMULATE, fullBuildProfile = true))).effective
        assertTrue(on.fullBuildProfile)
    }

    @Test
    fun fingerprintUsesRealRelease() {
        val p = DeviceProfiles.byId("galaxy_s23")!!
        assertEquals("samsung/dm1qxxx/dm1q:15/UP1A.231005.007/S911BXXS3BWL1:user/release-keys", p.fingerprint("15"))
        assertTrue(DeviceProfiles.ALL.all { it.isWellFormed() && it.hasExtendedFields() })
    }

    @Test
    fun syntheticCellIsStableAndInRange() {
        for (carrier in CarrierProfiles.ALL) {
            val c = SyntheticIds.cell(pkg, seed, carrier)
            assertEquals(c, SyntheticIds.cell(pkg, seed, carrier))
            assertTrue(c.tac in 1..65_533)
            assertTrue(c.eci in 1..268_435_455)
            assertTrue(c.pci in 0..503)
            assertTrue(c.nrPci in 0..1007)
            assertTrue(c.nci in 1L..68_719_476_735L)
            assertTrue(c.lac in 1..65_533)
            assertTrue(c.gsmCid in 1..65_535)
            assertTrue(c.bsic in 0..63)
            assertTrue(c.psc in 0..511)
            assertTrue(c.cpid in 0..127)
            assertTrue(c.earfcn > 0 && c.nrarfcn > 0 && c.uarfcn > 0)
        }
        val tm = CarrierProfiles.byId("tmobile_us")!!
        assertNotEquals(SyntheticIds.cell(pkg, seed, tm), SyntheticIds.cell(pkg, "ffeeddccbbaa99887766554433221100", tm))
    }

    @Test
    fun telephonySimulateCarriesCell() {
        val e = resolve(base.copy(telephony = TelephonyPolicy(Mode.SIMULATE, "vodafone_uk"))).effective
        assertEquals(SyntheticIds.cell(pkg, seed, CarrierProfiles.byId("vodafone_uk")!!), e.cell)
    }

    @Test
    fun jitterStaysWithinRadius() {
        val spec = LocationSpec(51.5, -0.12, 10f, 20.0, jitterMeters = 25f)
        val j = LocationJitter(Random(42))
        var now = 1_000L
        repeat(2_000) {
            now += 1_000
            val f = j.next(spec, now)
            val dy = (f.latitude - spec.latitude) * 111_320.0
            val dx = (f.longitude - spec.longitude) * 111_320.0 * cos(spec.latitude * PI / 180)
            assertTrue("drifted ${sqrt(dx * dx + dy * dy)} m", sqrt(dx * dx + dy * dy) <= 25.5)
            assertTrue(f.accuracyMeters in 7.9f..12.6f)
            assertTrue(f.speedMetersPerSecond in 0f..2f)
        }
    }

    @Test
    fun zeroJitterIsExact() {
        val spec = LocationSpec(10.0, 20.0, 5f, null)
        val f = LocationJitter(Random(1)).next(spec)
        assertEquals(10.0, f.latitude, 0.0)
        assertEquals(20.0, f.longitude, 0.0)
        assertEquals(5f, f.accuracyMeters)
        assertNull(f.bearingDegrees)
    }

    @Test
    fun restartNeededForLocaleAndBuildChanges() {
        val withLocale = base.copy(locale = LocalePolicy(Mode.SIMULATE, matchCarrier = false, languageTag = "de-DE", timeZoneId = "Europe/Berlin"))
        assertTrue(RestartAdvisor.startupFieldsDiffer(base, withLocale))
        assertTrue(RestartAdvisor.startupFieldsDiffer(withLocale, withLocale.copy(locale = withLocale.locale.copy(timeZoneId = "Europe/Paris"))))
        val matching = withLocale.copy(locale = withLocale.locale.copy(matchCarrier = true), telephony = TelephonyPolicy(Mode.SIMULATE, "orange_fr"))
        assertTrue(RestartAdvisor.startupFieldsDiffer(matching, matching.copy(telephony = TelephonyPolicy(Mode.SIMULATE, "telekom_de"))))
        val sim = base.copy(identifiers = base.identifiers.copy(deviceInfo = Mode.SIMULATE))
        assertTrue(RestartAdvisor.startupFieldsDiffer(sim, sim.copy(identifiers = sim.identifiers.copy(fullBuildProfile = true))))
        // Live-applied categories do not need a restart.
        assertFalse(RestartAdvisor.startupFieldsDiffer(base, base.copy(appList = AppListPolicy(Mode.RESTRICT))))
        assertFalse(RestartAdvisor.startupFieldsDiffer(base, base.copy(identifiers = base.identifiers.copy(advertisingId = Mode.RESTRICT))))
    }

    @Test
    fun savedLocationsAreSanitizedOnImport() {
        val list = listOf(
            SavedLocation("a", "  Home  ", 51.0, 0.1),
            SavedLocation("a", "dup", 1.0, 1.0),
            SavedLocation("b", "bad", 123.0, 0.0),
            SavedLocation("c", "", -33.0, 151.0),
        )
        val clean = SavedLocations.sanitize(list)
        assertEquals(listOf("a", "c"), clean.map { it.id })
        assertEquals("Home", clean[0].label)
        assertEquals("Place", clean[1].label)
    }

    @Test
    fun personaProducesCoherentIdentity() {
        val persona = IdentityPersonas.byId("de_telekom")!!
        val p = IdentityPersonas.apply(persona, base, newSeed = "ffeeddccbbaa99887766554433221100")
        val e = resolve(p).effective
        assertEquals("telekom_de", e.carrier?.id)
        assertEquals("de-DE", e.localeTag)
        assertEquals("Europe/Berlin", e.timeZoneId)
        assertEquals("galaxy_a54", e.deviceProfile?.id)
        assertEquals(52.52, e.locationSpec!!.latitude, 0.001)
        assertTrue(e.fullBuildProfile)
        assertEquals(Mode.SIMULATE, e.advertising)
    }

    @Test
    fun templatesSanitizeNewCategories() {
        val t = Templates.sanitize(PolicyTemplate("t", "T", camera = Mode.SIMULATE, advertising = Mode.SIMULATE, mediaSources = setOf("images", "nope")))
        assertEquals(Mode.DEFAULT, t.camera)
        assertEquals(Mode.SIMULATE, t.advertising)
        assertEquals(setOf("images"), t.mediaSources)
    }
}
